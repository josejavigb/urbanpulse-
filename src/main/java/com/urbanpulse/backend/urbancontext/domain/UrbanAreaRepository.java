package com.urbanpulse.backend.urbancontext.domain;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface UrbanAreaRepository extends JpaRepository<UrbanArea, Long> {
    List<UrbanArea> findBySourceOrderByExternalIdAsc(String source);
    void deleteBySource(String source);
}
