package com.zomdroid;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.zomdroid.game.Build42Requirements;
import com.zomdroid.game.SuggestedPreset;

import java.util.Locale;

/**
 * What this phone is, and what that means for Build 41 vs Build 42 (Zomdroid BR Alpha 1).
 *
 * <p>The fork exists for phones the upstream defaults serve badly - the reference device is a
 * Galaxy S21 FE 5G (Exynos 2100, Mali-G78, 6 GB) - so the first screen a player can check says
 * plainly which build is the primary target on their hardware and which preset will be offered,
 * instead of leaving them to discover it from a crash. On a 6 GB Mali phone Build 41 is the
 * recommendation and Build 42 is experimental, with closes from lack of memory expected; the
 * verdict reuses {@link Build42Requirements} so the diagnostics can never disagree with the
 * install-time warning.
 *
 * <p>Read-only: collecting this changes no setting. Presets still land only on new instances or
 * by the player's own tap in Settings.
 */
public final class DeviceDiagnostics {

    /** How a game build looks on this phone. */
    public enum Verdict {
        /** The build to play on this hardware. */
        RECOMMENDED,
        /** Starts and plays, with limits the player should know about. */
        WITH_LIMITS,
        /** May start; closes from lack of memory are expected. */
        EXPERIMENTAL,
        /** Not a sensible target on this hardware. */
        NOT_RECOMMENDED
    }

    @NonNull public final String model;
    @NonNull public final String soc;
    @NonNull public final String gpu;
    public final long totalRamBytes;
    public final long availableRamBytes;
    @NonNull public final String androidVersion;
    public final long freeStorageBytes;
    public final boolean mali;
    public final boolean exynos;
    public final boolean lowMemoryMali;

    private DeviceDiagnostics(@NonNull String model, @NonNull String soc, @NonNull String gpu,
                              long totalRamBytes, long availableRamBytes,
                              @NonNull String androidVersion, long freeStorageBytes,
                              boolean mali, boolean exynos, boolean lowMemoryMali) {
        this.model = model;
        this.soc = soc;
        this.gpu = gpu;
        this.totalRamBytes = totalRamBytes;
        this.availableRamBytes = availableRamBytes;
        this.androidVersion = androidVersion;
        this.freeStorageBytes = freeStorageBytes;
        this.mali = mali;
        this.exynos = exynos;
        this.lowMemoryMali = lowMemoryMali;
    }

    @NonNull
    public static DeviceDiagnostics collect(@NonNull Context context) {
        GpuInfo gpuInfo = GpuInfo.query();

        long totalRam = 0;
        long availableRam = 0;
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            totalRam = info.totalMem;
            availableRam = info.availMem;
        }

        long freeStorage = -1;
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            freeStorage = stat.getAvailableBytes();
        } catch (RuntimeException ignored) {
            // Reported as unknown; a diagnostics screen must never crash the settings.
        }

        String vendor = SuggestedPreset.detectGpuVendor();
        return new DeviceDiagnostics(
                displayModel(),
                displaySoc(),
                gpuInfo.displayName(),
                totalRam,
                availableRam,
                Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                freeStorage,
                gpuInfo.isMali(),
                SuggestedPreset.EXYNOS.equals(vendor),
                SuggestedPreset.isLowMemoryMali());
    }

    @NonNull
    private static String displayModel() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        if (model.isEmpty()) return manufacturer.isEmpty() ? "?" : manufacturer;
        // Samsung models already read as "SM-G990E"; the maker in front is what a person scans for.
        return manufacturer.isEmpty() || model.toLowerCase(Locale.US)
                .startsWith(manufacturer.toLowerCase(Locale.US))
                ? model : manufacturer + " " + model;
    }

    @NonNull
    private static String displaySoc() {
        // SOC_MODEL/SOC_MANUFACTURER exist only from API 31; referencing them below that throws
        // NoSuchFieldError (see SuggestedPreset.detectGpuVendor for the field report).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            String maker = Build.SOC_MANUFACTURER;
            String model = Build.SOC_MODEL;
            if (model != null && !model.trim().isEmpty()) {
                return maker == null || maker.trim().isEmpty()
                        ? model.trim() : maker.trim() + " " + model.trim();
            }
        }
        String hardware = Build.HARDWARE;
        return hardware == null || hardware.trim().isEmpty() ? "?" : hardware.trim();
    }

    /**
     * RAM as sold: MemTotal lands well under the number on the box (a 6 GB phone reports about
     * 5.5 GB, an 8 GB one 6.9-7.6, a 12 GB one about 11), so the reported size is snapped up to
     * the next marketed class. Plain rounding up is not enough: ceil(11.0) is 11, which is no
     * class anyone sells and would demote a 12 GB phone's Build 42 verdict.
     */
    public long marketedRamGb() {
        return marketedRamGb(totalRamBytes);
    }

    private static final long[] MARKETED_RAM_CLASSES_GB = {2, 3, 4, 6, 8, 10, 12, 16, 18, 24};

    static long marketedRamGb(long totalRamBytes) {
        if (totalRamBytes <= 0) return 0;
        double reportedGb = totalRamBytes / (1024.0 * 1024.0 * 1024.0);
        for (long marketedClass : MARKETED_RAM_CLASSES_GB) {
            if (reportedGb <= marketedClass) return marketedClass;
        }
        return (long) Math.ceil(reportedGb);
    }

    @NonNull
    public Verdict build41Verdict() {
        return build41Verdict(marketedRamGb());
    }

    static Verdict build41Verdict(long marketedRamGb) {
        if (marketedRamGb >= 6) return Verdict.RECOMMENDED;
        if (marketedRamGb >= 4) return Verdict.WITH_LIMITS;
        return Verdict.NOT_RECOMMENDED;
    }

    @NonNull
    public Verdict build42Verdict() {
        return build42Verdict(totalRamBytes / 1024, gpu, marketedRamGb());
    }

    static Verdict build42Verdict(long totalMemKb, @Nullable String glRenderer, long marketedRamGb) {
        // Same bound as the install-time warning: below it, Build 42 is experimental and closes
        // from lack of memory are expected (6 GB phones included, Mali-G78 or not).
        if (Build42Requirements.isBelow(totalMemKb, glRenderer)) return Verdict.EXPERIMENTAL;
        if (marketedRamGb >= 12) return Verdict.RECOMMENDED;
        return Verdict.WITH_LIMITS;
    }

    /** The whole report as plain text, one fact per line, for the settings card. */
    @NonNull
    public String report(@NonNull Context context) {
        StringBuilder out = new StringBuilder();
        line(out, context.getString(R.string.diag_model), model);
        line(out, context.getString(R.string.diag_soc), soc);
        line(out, context.getString(R.string.diag_gpu), gpu);
        line(out, context.getString(R.string.diag_ram),
                context.getString(R.string.diag_ram_value,
                        formatGb(totalRamBytes), formatGb(availableRamBytes)));
        line(out, context.getString(R.string.diag_android), androidVersion);
        line(out, context.getString(R.string.diag_storage),
                freeStorageBytes < 0
                        ? context.getString(R.string.diag_unknown)
                        : formatGb(freeStorageBytes));
        if (lowMemoryMali) {
            out.append('\n').append(context.getString(R.string.diag_profile_low_memory_mali));
        }
        out.append('\n').append(context.getString(R.string.diag_build41_verdict,
                verdictText(context, build41Verdict()),
                context.getString(SuggestedPreset.forBuild41().getLabelRes())));
        out.append('\n').append(context.getString(R.string.diag_build42_verdict,
                verdictText(context, build42Verdict()),
                context.getString(SuggestedPreset
                        .forBuild42(SuggestedPreset.detectGpuVendor()).getLabelRes())));
        if (build42Verdict() == Verdict.EXPERIMENTAL) {
            out.append('\n').append(context.getString(R.string.diag_build42_experimental_note));
        }
        if (freeStorageBytes >= 0 && freeStorageBytes < 10L * 1024 * 1024 * 1024) {
            out.append('\n').append(context.getString(R.string.diag_storage_low_note));
        }
        return out.toString();
    }

    private static void line(@NonNull StringBuilder out, @NonNull String label,
                             @NonNull String value) {
        if (out.length() > 0) out.append('\n');
        out.append(label).append(": ").append(value);
    }

    @NonNull
    private static String verdictText(@NonNull Context context, @NonNull Verdict verdict) {
        switch (verdict) {
            case RECOMMENDED:
                return context.getString(R.string.diag_verdict_recommended);
            case WITH_LIMITS:
                return context.getString(R.string.diag_verdict_with_limits);
            case EXPERIMENTAL:
                return context.getString(R.string.diag_verdict_experimental);
            default:
                return context.getString(R.string.diag_verdict_not_recommended);
        }
    }

    @NonNull
    static String formatGb(long bytes) {
        if (bytes <= 0) return "?";
        return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
