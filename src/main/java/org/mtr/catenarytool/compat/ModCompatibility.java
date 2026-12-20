package org.mtr.catenarytool.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.text.Text;

import java.util.Optional;

/**
 * 启动依赖校验：MTR >= 4.0.0 且 MSD >= 1.4.0。
 */
public final class ModCompatibility {

    public static final Version MIN_MTR = parse("4.0.0-0");
    public static final Version MIN_MSD = parse("1.4.0");

    private ModCompatibility() {
    }

    public static Report check() {
        Optional<ModContainer> mtr = FabricLoader.getInstance().getModContainer("mtr");
        Optional<ModContainer> msd = FabricLoader.getInstance().getModContainer("msd");

        String mtrVersion = mtr.map(container -> container.getMetadata().getVersion().getFriendlyString()).orElse(null);
        String msdVersion = msd.map(container -> container.getMetadata().getVersion().getFriendlyString()).orElse(null);

        boolean mtrPresent = mtr.isPresent();
        boolean msdPresent = msd.isPresent();
        boolean mtrVersionOk = mtrPresent && atLeast(mtrVersion, MIN_MTR);
        boolean msdVersionOk = msdPresent && atLeast(msdVersion, MIN_MSD);

        return new Report(mtrPresent, mtrVersionOk, mtrVersion, msdPresent, msdVersionOk, msdVersion);
    }

    private static boolean atLeast(String version, Version minimum) {
        if (version == null) {
            return false;
        }
        try {
            return Version.parse(version).compareTo(minimum) >= 0;
        } catch (VersionParsingException e) {
            return false;
        }
    }

    private static Version parse(String value) {
        try {
            return Version.parse(value);
        } catch (VersionParsingException e) {
            throw new IllegalStateException(
                    Text.translatable("compat.mtr_catenary_tool.parse_error", value).getString(), e);
        }
    }

    public record Report(
            boolean mtrPresent,
            boolean mtrVersionOk,
            String mtrVersion,
            boolean msdPresent,
            boolean msdVersionOk,
            String msdVersion
    ) {
        public boolean ok() {
            return mtrPresent && mtrVersionOk && msdPresent && msdVersionOk;
        }

        public String summary() {
            String mtr = describe(mtrPresent, mtrVersionOk, mtrVersion, ">= " + MIN_MTR.getFriendlyString());
            String msd = describe(msdPresent, msdVersionOk, msdVersion, ">= " + MIN_MSD.getFriendlyString());
            return Text.translatable("compat.mtr_catenary_tool.summary", mtr, msd).getString();
        }

        private static String describe(boolean present, boolean versionOk, String version, String minimum) {
            if (!present) {
                return Text.translatable("compat.mtr_catenary_tool.missing", minimum).getString();
            }
            if (!versionOk) {
                return Text.translatable("compat.mtr_catenary_tool.too_old", version, minimum).getString();
            }
            return Text.translatable("compat.mtr_catenary_tool.ok", version).getString();
        }
    }
}
