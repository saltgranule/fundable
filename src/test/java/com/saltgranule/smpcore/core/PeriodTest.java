package com.saltgranule.smpcore.core;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class PeriodTest {

    static long at(String localTime) {
        return LocalDateTime.parse(localTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @Test
    void daysResetAtLocalMidnightAndWeeksOnMonday() {
        var day = Period.hours(24);
        assertEquals(day.current(at("2026-12-07T00:00")), day.current(at("2026-12-07T23:59")));
        assertEquals(day.current(at("2026-12-07T23:59")) + 1, day.current(at("2026-12-08T00:00")));

        var week = Period.hours(168); // 2026-12-07 is a Monday
        assertEquals(week.current(at("2026-12-07T00:00")), week.current(at("2026-12-13T23:59")));
        assertEquals(week.current(at("2026-12-06T23:59")) + 1, week.current(at("2026-12-07T00:00")));
    }
}
