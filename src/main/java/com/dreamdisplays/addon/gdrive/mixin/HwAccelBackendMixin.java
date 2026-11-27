package com.dreamdisplays.addon.gdrive.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dreamdisplays.media.player.process.HwAccelBackend$Companion", remap = false)
public class HwAccelBackendMixin {

    @Inject(method = "looksLikeHwAccelFailure", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$looksLikeHwAccelFailure(String stderr, CallbackInfoReturnable<Boolean> cir) {
        if (stderr != null) {
            String lower = stderr.toLowerCase();
            if (lower.contains("hwdownload")
                    || lower.contains("invalid output format nv12 for hwframe download")
                    || lower.contains("failed to configure output pad")
                    || lower.contains("parsed_hwdownload")
                    || lower.contains("impossible to convert between the formats")
                    || lower.contains("auto_scale")
                    || lower.contains("error reinitializing filters")
                    || lower.contains("could not open encoder before eof")
                    || lower.contains("yuvj420p")) {
                cir.setReturnValue(true);
            }
        }
    }
}
