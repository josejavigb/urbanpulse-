package com.urbanpulse.backend.urbancontext.domain;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface UrbanAssetRepository extends JpaRepository<UrbanAsset, Long> {
    void deleteBySource(String source);
    List<UrbanAsset> findByLatitudeBetweenAndLongitudeBetween(double minLat, double maxLat, double minLon, double maxLon);
}
