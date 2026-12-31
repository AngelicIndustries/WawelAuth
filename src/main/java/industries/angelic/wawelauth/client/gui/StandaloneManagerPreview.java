package industries.angelic.wawelauth.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import industries.angelic.wawelauth.api.WawelTextureResolver;
import industries.angelic.wawelauth.client.render.ModernRenderers;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.SkinModel;

/** Render front and rear views directly from the resolver's texture layout, even before a world exists. */
@SideOnly(Side.CLIENT)
final class StandaloneManagerPreview extends ModelBase {

    // ModelRenderer allocates a display list on first render. Reuse each shape across all accounts and screens.
    private static final StandaloneManagerPreview LEGACY = new StandaloneManagerPreview(false, 4);
    private static final StandaloneManagerPreview MODERN = new StandaloneManagerPreview(true, 4);
    private static final StandaloneManagerPreview SLIM = new StandaloneManagerPreview(true, 3);

    private static final long START = Minecraft.getSystemTime();
    private static final int CELL_GAP = 6;
    private static final float PLAYER_HEIGHT = 1.8f;
    private static final float FACE_HEIGHT = 1.75f;

    private enum View {
        MANAGER,
        UPLOAD,
        CREATOR
    }

    private final ModelRenderer head, torso, rightArm, leftArm, rightLeg, leftLeg, cape;

    private StandaloneManagerPreview(boolean modern, int arm) {
        textureHeight = modern ? 64 : 32;
        // Share each joint with its outer layer, including the hat and sleeves.
        head = new ModelRenderer(this, 0, 0);
        head.addBox(-4, -8, -4, 8, 8, 8);
        head.setTextureOffset(32, 0)
            .addBox(-4, -8, -4, 8, 8, 8, .5f);
        torso = new ModelRenderer(this, 16, 16);
        torso.addBox(-4, 0, -2, 8, 12, 4);
        rightArm = new ModelRenderer(this, 40, 16);
        rightArm.setRotationPoint(-5, 2, 0);
        rightArm.addBox(1 - arm, -2, -2, arm, 12, 4);
        leftArm = new ModelRenderer(this, modern ? 32 : 40, modern ? 48 : 16);
        leftArm.mirror = !modern;
        leftArm.setRotationPoint(5, 2, 0);
        leftArm.addBox(-1, -2, -2, arm, 12, 4);
        rightLeg = new ModelRenderer(this, 0, 16);
        rightLeg.setRotationPoint(-1.9f, 12, 0);
        rightLeg.addBox(-2, 0, -2, 4, 12, 4);
        leftLeg = new ModelRenderer(this, modern ? 16 : 0, modern ? 48 : 16);
        leftLeg.mirror = !modern;
        leftLeg.setRotationPoint(1.9f, 12, 0);
        leftLeg.addBox(-2, 0, -2, 4, 12, 4);
        if (modern) {
            torso.setTextureOffset(16, 32)
                .addBox(-4, 0, -2, 8, 12, 4, .25f);
            rightArm.setTextureOffset(40, 32)
                .addBox(1 - arm, -2, -2, arm, 12, 4, .25f);
            leftArm.setTextureOffset(48, 48)
                .addBox(-1, -2, -2, arm, 12, 4, .25f);
            rightLeg.setTextureOffset(0, 32)
                .addBox(-2, 0, -2, 4, 12, 4, .25f);
            leftLeg.setTextureOffset(0, 48)
                .addBox(-2, 0, -2, 4, 12, 4, .25f);
        }
        cape = new ModelRenderer(this, 0, 0);
        cape.setTextureSize(64, 32);
        cape.addBox(-5, 0, -1, 10, 16, 1);
    }

    static void draw(WawelTextureResolver textures, ClientProvider provider, ClientAccount account, boolean showCape,
        int x, int y, int width, int height, int mouseX, int mouseY) {
        String name = StandaloneManagerSelection.name(account);
        ResourceLocation skin = textures.getSkin(account.getProfileUuid(), name, provider, false);
        ResourceLocation cape = textures.getCape(account.getProfileUuid(), name, provider, false);
        SkinModel model = textures.getResolvedSkinModel(account.getProfileUuid(), provider);
        if (model == null) model = account.getLocalSkinModel();
        draw(View.MANAGER, skin, showCape ? cape : null, model, x, y, width, height, mouseX, mouseY);
    }

    static void draw(ResourceLocation skin, ResourceLocation cape, SkinModel model, int x, int y, int width, int height,
        int mouseX, int mouseY) {
        draw(View.UPLOAD, skin, cape, model, x, y, width, height, mouseX, mouseY);
    }

    static void drawCreator(ResourceLocation skin, ResourceLocation cape, SkinModel model, int x, int y, int width,
        int height, int mouseX, int mouseY) {
        draw(View.CREATOR, skin, cape, model, x, y, width, height, mouseX, mouseY);
    }

    private static void draw(View view, ResourceLocation skin, ResourceLocation cape, SkinModel model, int x, int y,
        int width, int height, int mouseX, int mouseY) {
        if (height <= 20 || width <= 4) return;
        if (skin == null) skin = WawelTextureResolver.getDefaultSkin();
        StandaloneManagerPreview preview = !ModernRenderers.present() ? LEGACY
            : model == SkinModel.SLIM ? SLIM : MODERN;
        // The manager centers two 72x66 cells. Upload dialogs use smaller cells, five pixels higher.
        boolean manager = view == View.MANAGER;
        boolean both = true;
        int cellWidth = manager ? 72 : 64;
        int cellHeight = manager ? 66 : 62;
        int front = x + (width - CELL_GAP) / 2 - cellWidth / 2;
        if (view == View.CREATOR) {
            // The cape editor starts at the left and keeps just the rear view on narrow screens.
            int available = width - 4;
            both = available >= 52 * 2 + CELL_GAP;
            cellWidth = Math.min(84, both ? (available - CELL_GAP) / 2 : available);
            cellHeight = 100 * cellWidth / 84;
            front = x + cellWidth / 2;
        }
        int rear = both ? front + cellWidth + CELL_GAP : front;
        cellHeight = Math.min(cellHeight, height - 20);
        float scale = cellHeight / PLAYER_HEIGHT;
        // Reserve the mode button row, then lower the player into the free space beside it.
        int rowHeight = height - (manager ? 25 : 26);
        int feet = y + (rowHeight + cellHeight) / 2 + (manager ? 13 : 8);
        int face = Math.round(feet - FACE_HEIGHT * scale);
        // A modal sends off-screen coordinates to suspend hover on its parent.
        boolean trackMouse = mouseX >= 0 && mouseY >= 0;
        float yaw = trackMouse ? (float) Math.toDegrees(Math.atan2(mouseX - front, 40)) : 0;
        float pitch = trackMouse ? (float) Math.atan2(mouseY - face, 40) * 20 : 0;
        preview.idle((Minecraft.getSystemTime() - START) / 50L);
        PopupFrame.beginScissor(Minecraft.getMinecraft(), x, y, width, height);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_COLOR_MATERIAL);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, .1f);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1, 1, 1, 1);
            if (both) preview.render(skin, cape, front, feet, scale, false, yaw, pitch);
            preview.render(skin, cape, rear, feet, scale, true, 0, 0);
            // Keep model depth out of subsequent tooltips and modals.
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        } finally {
            GL11.glPopAttrib();
            PopupFrame.endScissor();
        }
    }

    // ModelBiped's idle pose, without a world or an Entity for other mods to modify.
    private void idle(float age) {
        rightArm.rotateAngleZ = MathHelper.cos(age * .09f) * .05f + .05f;
        leftArm.rotateAngleZ = -rightArm.rotateAngleZ;
        rightArm.rotateAngleX = MathHelper.sin(age * .067f) * .05f;
        leftArm.rotateAngleX = -rightArm.rotateAngleX;
    }

    private void render(ResourceLocation skin, ResourceLocation cloak, int x, int feet, float scale, boolean back,
        float yaw, float pitch) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(x, feet, 50);
            GL11.glScalef(scale, -scale, scale);
            GL11.glPushMatrix();
            GL11.glRotatef(back ? 180 : 135, 0, 1, 0);
            RenderHelper.enableStandardItemLighting();
            GL11.glPopMatrix();

            // Orbit around the feet, then tilt the head separately at the neck.
            GL11.glRotatef(pitch, 1, 0, 0);
            if (!back) GL11.glRotatef(180 + yaw, 0, 1, 0);
            head.rotateAngleX = (float) Math.toRadians(pitch);
            // RenderPlayer scales a 16-pixel block to 15/16 and lifts the feet by 1/8 pixel.
            float pixel = .9375f / 16;
            GL11.glScalef(-pixel, -pixel, pixel);
            GL11.glTranslatef(0, -24.125f, 0);
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(skin);
            head.render(1);
            torso.render(1);
            rightArm.render(1);
            leftArm.render(1);
            rightLeg.render(1);
            leftLeg.render(1);
            if (cloak != null) {
                Minecraft.getMinecraft()
                    .getTextureManager()
                    .bindTexture(cloak);
                GL11.glTranslatef(0, 0, 2);
                GL11.glRotatef(6, 1, 0, 0);
                GL11.glRotatef(180, 0, 1, 0);
                cape.render(1);
            }
        } finally {
            GL11.glPopMatrix();
        }
    }
}
