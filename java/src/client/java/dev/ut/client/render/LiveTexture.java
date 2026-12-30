package dev.ut.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/** A texture made of pixels this mod paints itself, on the graphics card under {@code id} until it is closed. */
public final class LiveTexture implements AutoCloseable {
    private final Identifier id;
    private final NativeImage image;
    private final TextureResources texture;

    /** Owns {@code image} from now on. */
    public LiveTexture(Identifier id, NativeImage image) {
        this.id = id;
        this.image = image;
        this.texture = TextureResources.from2dImage(id::toString, image);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
    }

    public NativeImage pixels() {
        return image;
    }

    public void upload() {
        image.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.texture());
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        texture.close();
        image.close();
    }
}
