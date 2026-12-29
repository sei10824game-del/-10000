package com.rlclones.mixin;

import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Radium and Canary (Lithium for Forge) write anew the very methods some of ours make quicker, and two at the same line keep the game from starting ({@code require = 0}
 * does not help against a method written anew). Theirs does as well: ours stays out.
 */
public final class OtherMods implements IMixinConfigPlugin {
    private static final Set<String> THEIRS_TOO = Set.of("EntityDataReadMixin", "ChunkLookupMixin");

    private final boolean lithium = LoadingModList.get().getModFileById("radium") != null || LoadingModList.get().getModFileById("canary") != null;

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return !lithium || !THEIRS_TOO.contains(mixin.substring(mixin.lastIndexOf('.') + 1));
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> mine, Set<String> others) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }
}
