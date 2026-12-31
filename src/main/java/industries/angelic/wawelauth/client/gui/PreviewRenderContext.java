package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;

import industries.angelic.wawelauth.client.fakeworld.DummyEntityClientPlayerMP;
import industries.angelic.wawelauth.client.fakeworld.DummyWorldClient;
import industries.angelic.wawelauth.client.fakeworld.PreviewEntityRenderContext;

/** Supply the camera and world expected by player render hooks for the duration of a GUI draw. */
final class PreviewRenderContext implements AutoCloseable {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final RenderManager manager = RenderManager.instance;
    private final WorldClient world = mc.theWorld;
    private final EntityClientPlayerMP player = mc.thePlayer;
    private final EntityLivingBase camera = mc.renderViewEntity;
    private final boolean preview = PreviewEntityRenderContext.isRenderingInGui;
    private final World renderWorld = manager.worldObj;
    private final EntityLivingBase viewer = manager.livingPlayer;
    private final Entity target = manager.field_147941_i;
    private final TextureManager textures = manager.renderEngine;
    private final GameSettings options = manager.options;
    private final float yaw = manager.playerViewY, pitch = manager.playerViewX;
    private final double x = manager.viewerPosX, y = manager.viewerPosY, z = manager.viewerPosZ;
    private final float lightX = OpenGlHelper.lastBrightnessX, lightY = OpenGlHelper.lastBrightnessY;

    PreviewRenderContext(PlayerPreviewEntity entity) {
        PlayerPreviewEntity.ensureIsolatedRenderer();
        EntityClientPlayerMP dummy = DummyEntityClientPlayerMP.INSTANCE;
        PreviewEntityRenderContext.isRenderingInGui = true;
        mc.theWorld = DummyWorldClient.INSTANCE;
        mc.thePlayer = dummy;
        mc.renderViewEntity = entity;
        manager.worldObj = entity.worldObj;
        manager.livingPlayer = entity;
        manager.field_147941_i = entity;
        manager.renderEngine = mc.getTextureManager();
        manager.options = mc.gameSettings;
        manager.playerViewY = 180;
        manager.playerViewX = 0;
        manager.viewerPosX = manager.viewerPosY = manager.viewerPosZ = 0;
    }

    @Override
    public void close() {
        mc.theWorld = world;
        mc.thePlayer = player;
        mc.renderViewEntity = camera;
        PreviewEntityRenderContext.isRenderingInGui = preview;
        manager.worldObj = renderWorld;
        manager.livingPlayer = viewer;
        manager.field_147941_i = target;
        manager.renderEngine = textures;
        manager.options = options;
        manager.playerViewY = yaw;
        manager.playerViewX = pitch;
        manager.viewerPosX = x;
        manager.viewerPosY = y;
        manager.viewerPosZ = z;
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
    }
}
