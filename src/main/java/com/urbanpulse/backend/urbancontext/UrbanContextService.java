package com.urbanpulse.backend.urbancontext;

import com.urbanpulse.backend.incidents.IncidentCreated;
import com.urbanpulse.backend.shared.geo.*;
import com.urbanpulse.backend.urbancontext.domain.*;
import com.urbanpulse.backend.urbancontext.UrbanContextResponse.AssetSelection;
import org.springframework.beans.factory.annotation.*;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class UrbanContextService {
    private static final int MAX_DISTRICT_CANDIDATES = 101;
    private final UrbanContextRepository contexts;
    private final ExternalObservationRepository observations;
    private final UrbanAreaRepository areas;
    private final UrbanAssetRepository assets;
    private final UrbanSourceStateRepository states;
    private final ContextResolver resolver;
    private final Clock clock;
    private final double radiusMeters;
    private final com.urbanpulse.backend.urbancontext.remote.DistrictCatalogProjection districtCatalog;
    private final boolean remote;
    private final JsonMapper mapper = JsonMapper.builder().build();
    public UrbanContextService(UrbanContextRepository contexts, ExternalObservationRepository observations,
            UrbanAreaRepository areas, UrbanAssetRepository assets, UrbanSourceStateRepository states,
            ContextResolver resolver, @Qualifier("urbanContextClock") Clock clock,
            @Value("${urbanpulse.context.radius-meters:100}") double radiusMeters,
            com.urbanpulse.backend.urbancontext.remote.DistrictCatalogProjection districtCatalog,
            @Value("${urbanpulse.context.mode:local}") String mode) {
        if (!Double.isFinite(radiusMeters) || radiusMeters <= 0 || radiusMeters > 5000) {
            throw new IllegalArgumentException("El radio urbano debe estar entre 0 y 5000 metros, sin incluir cero");
        }
        if(!Set.of("local","remote").contains(mode))throw new IllegalArgumentException("El modo de contexto debe ser local o remote");
        this.contexts = contexts; this.observations = observations; this.areas = areas; this.assets = assets;
        this.states = states; this.resolver = resolver; this.clock = clock; this.radiusMeters = radiusMeters;
        this.districtCatalog=districtCatalog;this.remote="remote".equals(mode);
    }
    @Transactional
    public void enrich(IncidentCreated event) {
        if (contexts.existsById(event.incidentId())) { return; }
        GeoBoundingBox box = GeoBoundingBox.around(new GeoPoint(event.latitude(), event.longitude()), radiusMeters);
        List<UrbanArea> territories = new ArrayList<>(areas.findBySourceOrderByExternalIdAsc("NEIGHBORHOODS"));
        territories.addAll(areas.findBySourceOrderByExternalIdAsc("DISTRICTS"));
        var candidates = assets.findByLatitudeBetweenAndLongitudeBetween(box.minLatitude(), box.maxLatitude(),
                box.minLongitude(), box.maxLongitude());
        UrbanContextResponse snapshot = resolver.resolve(event, clock.instant().truncatedTo(ChronoUnit.MICROS),
                radiusMeters, territories, candidates, states.findAll());
        if (contexts.insertIfAbsent(event.incidentId(), mapper.writeValueAsString(snapshot), event.incidentUuid()) == 1) {
            observations.saveAll(snapshot.sources().stream().map(o -> new ExternalObservation(event.incidentId(), o)).toList());
        }
    }
    /** Identidad local de auditoría: los contextos anteriores conservan null. No forma parte del DTO HTTP. */
    @Transactional(readOnly = true)
    UUID incidentUuidForAudit(Long incidentId) {
        UUID operational=contexts.operationUuidOf(incidentId);
        if(operational!=null)return operational;
        return contexts.findById(incidentId).orElseThrow(UrbanContextNotFoundException::new).getIncidentUuid();
    }
    @Transactional(readOnly = true)
    public UrbanContextResponse findByIncidentId(Long incidentId) {
        Long origin=contexts.originOf(incidentId);
        UrbanContext context = contexts.findById(origin==null?incidentId:origin).orElseThrow(UrbanContextNotFoundException::new);
        UrbanContextResponse snapshot = mapper.readValue(context.getSnapshotJson(), UrbanContextResponse.class);
        AssetSelection selected = context.getSelectedAssetExternalId() == null ? null
                : new AssetSelection(context.getSelectedAssetExternalId(), UrbanSource.valueOf(context.getSelectedAssetSource()));
        return new UrbanContextResponse(incidentId, snapshot.location(), snapshot.reportedAt(), snapshot.enrichedAt(),
                snapshot.quality(), snapshot.neighborhoods(), snapshot.districts(), snapshot.nearbyAssets(), snapshot.sources(), selected, snapshot.radiusMeters(),snapshot.weather(),snapshot.weatherCode());
    }
    @Transactional(readOnly = true)
    public List<DistrictOption> listDistricts() {
        if(remote){var copy=districtCatalog.current();if(copy.isPresent())return copy.get();}
        return areas.findBySourceOrderByExternalIdAsc(UrbanSource.DISTRICTS.name()).stream()
                .map(area -> new DistrictOption(area.getExternalId(), area.getName()))
                .toList();
    }
    @Transactional(readOnly = true)
    public List<Long> filterIncidentIdsByDistrict(List<Long> candidateIncidentIds, String districtExternalId) {
        List<Long> candidates = List.copyOf(candidateIncidentIds);
        if (candidates.size() > MAX_DISTRICT_CANDIDATES) {
            throw new IllegalArgumentException("No se pueden filtrar más de 101 incidencias por lote");
        }
        if (candidates.isEmpty()) {
            return List.of();
        }
        Objects.requireNonNull(districtExternalId, "districtExternalId no puede ser null");

        Set<Long> matches = new HashSet<>();
        Map<Long,Long> origins=new HashMap<>();
        for(Object[] row:contexts.originsOf(candidates))if(row[1]!=null)origins.put(((Number)row[0]).longValue(),((Number)row[1]).longValue());
        Map<Long,UrbanContext> photos=new HashMap<>();
        contexts.findAllById(candidates.stream().map(id->origins.getOrDefault(id,id)).distinct().toList())
                .forEach(photo->photos.put(photo.getIncidentId(),photo));
        for (Long candidate : new LinkedHashSet<>(candidates)) {
            var context=photos.get(origins.getOrDefault(candidate,candidate));
            if(context==null)continue;
            UrbanContextResponse snapshot = mapper.readValue(context.getSnapshotJson(), UrbanContextResponse.class);
            boolean matchesDistrict = snapshot.districts().stream()
                    .anyMatch(district -> district.source() == UrbanSource.DISTRICTS
                            && district.externalId().equals(districtExternalId));
            if (matchesDistrict) {
                matches.add(candidate);
            }
        }
        return candidates.stream().distinct().filter(matches::contains).toList();
    }
    @Transactional
    public UrbanContextResponse selectAsset(Long incidentId, AssetSelection selection) {
        UrbanContextResponse snapshot = findByIncidentId(incidentId);
        if (selection == null || snapshot.nearbyAssets().stream().noneMatch(a -> a.externalId().equals(selection.externalId())
                && a.source() == selection.source())) { throw new InvalidUrbanAssetException(); }
        Long origin=contexts.originOf(incidentId);
        contexts.findById(origin==null?incidentId:origin).orElseThrow(UrbanContextNotFoundException::new)
                .select(selection.externalId(), selection.source().name());
        try {
            // Detectar el conflicto dentro del servicio, antes del commit del proxy transaccional.
            contexts.flush();
        } catch (OptimisticLockingFailureException conflict) {
            throw new UrbanContextConflictException();
        }
        return findByIncidentId(incidentId);
    }
}
