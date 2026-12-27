package com.zomdroid;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * The verdict table behind the diagnostics card. The reference device is a Galaxy S21 FE 5G:
 * Exynos 2100, Mali-G78, 6 GB sold (about 5.5 GB of MemTotal) - Build 41 recommended,
 * Build 42 experimental.
 */
public class DeviceDiagnosticsTest {

    private static long kb(double gb) {
        return (long) (gb * 1024 * 1024);
    }

    @Test
    public void marketedRamRoundsUp() {
        assertEquals(6, DeviceDiagnostics.marketedRamGb(kb(5.5) * 1024));
        // The low end of the 8 GB range Build42Requirements documents (6.9-7.6 GB reported).
        assertEquals(8, DeviceDiagnostics.marketedRamGb(kb(6.9) * 1024));
        assertEquals(8, DeviceDiagnostics.marketedRamGb(kb(7.3) * 1024));
        // A 12 GB phone reporting 11.0 GB or less is still a 12 GB phone, not an 11 GB one.
        assertEquals(12, DeviceDiagnostics.marketedRamGb(kb(10.9) * 1024));
        assertEquals(12, DeviceDiagnostics.marketedRamGb(kb(11.0) * 1024));
        assertEquals(0, DeviceDiagnostics.marketedRamGb(0));
    }

    @Test
    public void build41IsTheTargetOnSixGigabytes() {
        assertEquals(DeviceDiagnostics.Verdict.RECOMMENDED, DeviceDiagnostics.build41Verdict(6));
        assertEquals(DeviceDiagnostics.Verdict.RECOMMENDED, DeviceDiagnostics.build41Verdict(8));
        assertEquals(DeviceDiagnostics.Verdict.WITH_LIMITS, DeviceDiagnostics.build41Verdict(4));
        assertEquals(DeviceDiagnostics.Verdict.NOT_RECOMMENDED, DeviceDiagnostics.build41Verdict(3));
    }

    @Test
    public void build42IsExperimentalOnTheReferencePhone() {
        // Galaxy S21 FE 5G, 6 GB: a strong Mali-G78 does not buy back the missing RAM.
        assertEquals(DeviceDiagnostics.Verdict.EXPERIMENTAL,
                DeviceDiagnostics.build42Verdict(kb(5.5), "Mali-G78 MC14", 6));
        // Weak Mali is experimental whatever the RAM, same bound as the install warning.
        assertEquals(DeviceDiagnostics.Verdict.EXPERIMENTAL,
                DeviceDiagnostics.build42Verdict(kb(11.0), "Mali-G57 MC2", 12));
    }

    @Test
    public void build42ScalesWithRamAboveTheBound() {
        assertEquals(DeviceDiagnostics.Verdict.WITH_LIMITS,
                DeviceDiagnostics.build42Verdict(kb(7.3), "Mali-G610 MC4", 8));
        assertEquals(DeviceDiagnostics.Verdict.RECOMMENDED,
                DeviceDiagnostics.build42Verdict(kb(11.0), "Adreno (TM) 740", 12));
    }
}
