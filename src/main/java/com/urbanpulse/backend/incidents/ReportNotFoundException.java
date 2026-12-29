package com.urbanpulse.backend.incidents;

import com.urbanpulse.backend.shared.DomainException;
import org.springframework.http.HttpStatus;

/** La incidencia no tiene ese reporte (spec incidents/018). */
public class ReportNotFoundException extends DomainException {

    public ReportNotFoundException(Long reportId) {
        super(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "La incidencia no tiene el reporte " + reportId);
    }
}
