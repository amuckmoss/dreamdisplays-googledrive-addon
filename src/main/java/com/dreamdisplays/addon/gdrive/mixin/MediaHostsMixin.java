package com.dreamdisplays.addon.gdrive.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "com.dreamdisplays.shared.policy.MediaHosts", remap = false)
public class MediaHostsMixin {

    @Inject(method = "refererFor", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$refererFor(String url, CallbackInfoReturnable<String> cir) {
        if (url != null) {
            String lower = url.toLowerCase();
            if (lower.contains("drive.google.com") || lower.contains("drive.usercontent.google.com")
                    || lower.contains(".c.drive.google.com") || lower.contains("docs.google.com")) {
                cir.setReturnValue("https://drive.google.com/");
            }
        }
    }

    @Inject(method = "isFirstParty", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$isFirstParty(String url, CallbackInfoReturnable<Boolean> cir) {
        if (url != null) {
            String lower = url.toLowerCase();
            if (lower.contains("drive.google.com") || lower.contains("drive.usercontent.google.com")
                    || lower.contains(".c.drive.google.com") || lower.contains("docs.google.com")) {
                cir.setReturnValue(true);
            }
        }
    }
}
