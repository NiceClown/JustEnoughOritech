package com.justenoughoritech.mixin;

import com.justenoughoritech.client.ProjectionController;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "keyPress(JIIII)V", at = @At("HEAD"), cancellable = true)
    private void justEnoughOritech$projectionKeys(long window, int key, int scanCode, int action, int modifiers,
                                                 CallbackInfo callback) {
        if (minecraft != null && minecraft.getWindow() != null
                && window == minecraft.getWindow().getWindow()
                && ProjectionController.handleProjectionKey(key, scanCode, action)) {
            callback.cancel();
        }
    }
}
