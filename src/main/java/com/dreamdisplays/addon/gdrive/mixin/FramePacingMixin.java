package com.dreamdisplays.addon.gdrive.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Mixin into DreamDisplays' FramePacing.
 *
 * DreamDisplays normally drops any frame that arrives more than 80ms behind the audio clock (-80000000L).
 * On massive, high-bitrate 8-10 GB+ videos, transient I-frame/B-frame decoding bursts can take
 * 90-150ms. Dropping those frames causes visible micro-skips, stuttering, and perceived "fast-forwarding".
 *
 * This mixin extends the drop threshold from 80ms to 300ms (-300000000L), allowing video frames to be
 * presented smoothly without drops, while still cleanly dropping genuinely broken or severely stale frames (>300ms).
 */
@Mixin(targets = "com.dreamdisplays.media.player.pipeline.FramePacing", remap = false)
public class FramePacingMixin {

    @ModifyConstant(method = "pace", constant = @Constant(longValue = -80000000L), remap = false)
    private long gdrive$expandDropThreshold(long original) {
        return -300_000_000L;
    }
}
