package com.urbanpulse.backend.identity.web;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Los campos null no cambian. Si llega el nombre, no puede estar en blanco.
 */
public record UpdateCategoryRequest(@Size(max = 100) @Pattern(regexp = "(?s).*\\S.*") String name,
                                    Long departmentId) {
}
