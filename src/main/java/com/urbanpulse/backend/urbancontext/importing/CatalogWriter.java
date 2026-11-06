package com.urbanpulse.backend.urbancontext.importing;

import com.urbanpulse.backend.urbancontext.UrbanSource;
import com.urbanpulse.backend.urbancontext.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.List;

@Service
public class CatalogWriter {
    private final UrbanAreaRepository areas;
    private final UrbanAssetRepository assets;
    private final UrbanSourceStateRepository states;
    public CatalogWriter(UrbanAreaRepository areas, UrbanAssetRepository assets, UrbanSourceStateRepository states) {
        this.areas = areas; this.assets = assets; this.states = states;
    }
    @Transactional
    public void replace(UrbanSource source, List<GeoJsonCatalogParser.Entry> entries, Instant now) {
        if (entries.isEmpty()) { throw new IllegalArgumentException("Catálogo vacío"); }
        if (source.point()) {
            assets.deleteBySource(source.name()); assets.flush();
            assets.saveAll(entries.stream().map(e -> new UrbanAsset(source.name(), e.externalId(), e.name(),
                    e.point().latitude(), e.point().longitude())).toList());
        } else {
            areas.deleteBySource(source.name()); areas.flush();
            areas.saveAll(entries.stream().map(e -> new UrbanArea(source.name(), e.externalId(), e.name(), e.geometryJson())).toList());
        }
        UrbanSourceState state = states.findById(source.name()).orElseGet(() -> new UrbanSourceState(source.name()));
        state.succeeded(now, now.plus(Duration.ofDays(2))); states.save(state);
    }
    @Transactional
    public void failed(UrbanSource source, Instant now) {
        UrbanSourceState state = states.findById(source.name()).orElseGet(() -> new UrbanSourceState(source.name()));
        state.failed(now); states.save(state);
    }
}
