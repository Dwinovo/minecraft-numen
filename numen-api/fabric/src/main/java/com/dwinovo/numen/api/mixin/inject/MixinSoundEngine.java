package com.dwinovo.numen.api.mixin.inject;

import com.dwinovo.numen.api.client.voice.VoicePcmSource;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;

/**
 * 同伴语音的取数——<b>Fabric 专属</b>。Fabric 运行 vanilla 字节码,
 * {@code SoundEngine.play} 对流式声音固定调用
 * {@code SoundBufferLibrary.getStream(sound.getPath(), loop)} 去开 ogg
 * (vanilla 1.20.1 的 {@link SoundInstance} 没有可覆写的取数钩子),所以在这里把带内存 PCM 的实例
 * ({@link VoicePcmSource}:同伴 3D 语音与设置界面 2D 试听)的取数换成
 * 它自带的流。
 *
 * <p>只管自己的声音,而且是包住这一处调用、不独占它:fabric-sound-api-v1 等别的模组也在这里换取数
 * (它用的是 {@code @Redirect},一处只容得下一个),不是我们的声音就原样交回去,由它们或原版来取。
 *
 * <p>Forge <b>不走这里</b>:其补丁把 {@code SoundEngine.play} 的取数改成调
 * {@code SoundInstance.getStream} 钩子,那侧由
 * {@code ForgeEntityVoiceSound}/{@code ForgeVoicePreviewSound} 直接覆写,零 mixin
 * (vanilla 形状的 INVOKE 在其运行时不存在,本 mixin 若留在 common 会因
 * 0 目标掀桌——这正是分家的原因)。
 */
@Mixin(SoundEngine.class)
public class MixinSoundEngine {

    @WrapOperation(method = "play",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundBufferLibrary;getStream(Lnet/minecraft/resources/ResourceLocation;Z)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<AudioStream> numen$voicePcmStream(SoundBufferLibrary library,
                                                                ResourceLocation path, boolean looping,
                                                                Operation<CompletableFuture<AudioStream>> original,
                                                                @Local(argsOnly = true) SoundInstance sound) {
        if (sound instanceof VoicePcmSource voice) {
            return voice.openStream();
        }
        return original.call(library, path, looping);
    }
}
