package com.urbanpulse.backend.lifecycle.web;

/**
 * Tamaños de página de los listados de lifecycle (ADR-0008). DEFAULT es texto porque lo pide @RequestParam.
 */
final class PageSizes {

    static final String DEFAULT = "20";
    static final int MIN = 1;
    static final int MAX = 100;

    private PageSizes() {
    }
}
