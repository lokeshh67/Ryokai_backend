package com.example.ryokai.service;

import java.time.LocalDate;

public interface BusinessCalendar {
    int calculateWorkingDays(LocalDate startDate, LocalDate endDate);
}
