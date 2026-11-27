package com.dreamdisplays.addon.gdrive.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Mixin into DreamDisplays' MediaHostGuard SSRF filter.
 *
 * Intercepts loopback proxy URLs (127.0.0.1, localhost, and /gdrive/stream) so that
 * local FFmpeg processes (both Video and Audio) can stream seamlessly without being rejected
 * by the SSRF non-public host check ("Refusing to open a media URL on a non-public host.").
 */
@Mixin(targets = "com.dreamdisplays.media.runtime.security.MediaHostGuard", remap = false)
public class MediaHostGuardMixin {

    private static boolean isLoopbackOrProxy(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        return lower.contains("/gdrive/stream")
                || lower.contains("127.0.0.1")
                || lower.contains("localhost")
                || lower.contains("::1")
                || lower.startsWith("http://127.0.0.1")
                || lower.startsWith("http://localhost");
    }

    @Inject(method = "<clinit>", at = @At("HEAD"), remap = false, require = 0)
    private static void gdrive$allowPrivateOnClinit(CallbackInfo ci) {
        try {
            System.setProperty("dreamdisplays.allowPrivateUrls", "true");
        } catch (Throwable ignored) {}
    }

    @Inject(method = "isAllowed", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$isAllowed(String url, CallbackInfoReturnable<Boolean> cir) {
        if (isLoopbackOrProxy(url)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "requireAllowed", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$requireAllowed(String url, CallbackInfo ci) {
        if (isLoopbackOrProxy(url)) {
            ci.cancel();
        }
    }

    @Inject(method = "resolveSafeUrl", at = @At("HEAD"), cancellable = true, remap = false)
    private void gdrive$resolveSafeUrl(String url, int maxRedirects, CallbackInfoReturnable<String> cir) {
        if (isLoopbackOrProxy(url)) {
            cir.setReturnValue(url);
        }
    }
}
