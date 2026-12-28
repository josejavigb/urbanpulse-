package com.urbanpulse.audit.query;

import java.time.LocalDate;

/** Los días de Madrid que pide una estadística, los dos incluidos. */
@ValidPeriod
interface StatsPeriod {

    LocalDate from();

    LocalDate to();
}
