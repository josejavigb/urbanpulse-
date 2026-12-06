package com.urbanpulse.backend.lifecycle.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Sugerencias de prioridad por categoría (spec lifecycle/012). Una fila por categoría como mucho: se listan enteras. */
public interface PrioritySuggestionRepository extends JpaRepository<PrioritySuggestion, Long> {

    List<PrioritySuggestion> findAllByOrderByCategoryIdAsc();
}
