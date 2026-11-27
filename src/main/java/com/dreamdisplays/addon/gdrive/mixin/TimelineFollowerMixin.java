package com.dreamdisplays.addon.gdrive.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Mixin into DreamDisplays' TimelineFollower.
 *
 * DreamDisplays uses an aggressive 1500ms catch-up tolerance (CATCH_UP_TOLERANCE_MS).
 * For long movies with keyframe intervals of 5-10 seconds, landing on an I-frame with >1500ms drift
 * causes TimelineFollower to thrash, repeatedly destroying the FFmpeg decoder and skipping forward
 * several times during the first minutes until backoff reaches 10,000ms.
 *
 * This mixin expands the baseline catch-up tolerance from 1500ms to 5000ms on both static and
 * instance targets, ensuring full compatibility across Sponge Mixin 0.8.5 (Forge) and 0.8.7 (Fabric/NeoForge).
 */
@Mixin(targets = "com.dreamdisplays.platform.client.displays.TimelineFollower", remap = false)
public class TimelineFollowerMixin {

    @ModifyConstant(
            method = "applyPending$lambda$0",
            constant = @Constant(longValue = 1500L),
            remap = false,
            require = 0
    )
    private static long gdrive$expandCatchUpToleranceStatic(long original) {
        return 5000L;
    }

    @ModifyConstant(
            method = "learnFromLanding",
            constant = @Constant(longValue = 1500L),
            remap = false,
            require = 0
    )
    private long gdrive$expandCatchUpToleranceInstance(long original) {
        return 5000L;
    }
}
