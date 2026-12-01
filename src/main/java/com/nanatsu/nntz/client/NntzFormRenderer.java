package com.nanatsu.nntz.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.nanatsu.nntz.NntzClientConfig;
import com.nanatsu.nntz.NntzEntity;
import com.nanatsu.nntz.NntzFormDefs;
import com.nanatsu.nntz.NntzForms;
import com.nanatsu.nntz.NntzMod;
import com.nanatsu.nntz.NntzPortDefs;
import com.nanatsu.nntz.NntzWaterForm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws the armor-like model(s) of a player's transformation on top of the normal player model. These models were
 * helmet "attachables" in the Bedrock addon; here they follow the player's head / arm / leg pose.
 * Rendering reuses a mob's GeckoLib renderer (only as the thing that knows how to draw a baked model).
 */
@Mod.EventBusSubscriber(modid = NntzMod.MODID, value = Dist.CLIENT)
public final class NntzFormRenderer {
    private NntzFormRenderer() {}

    private static boolean failed = false;
    private static int failures = 0;
    /** One bad frame (a missing texture, a model reloading...) must not switch the clothes and forms off for the whole session. */
    private static void fail(RuntimeException e) {
        failures++;
        if (failures <= 3) NntzMod.LOGGER.error("Error while drawing transformation / clothes models ({}/20)", failures, e);
        if (failures >= 20) {
            failed = true;
            NntzMod.LOGGER.error("Disabling transformation / clothes models after repeated errors");
        }
    }
    private static NntzEntity dummy;
    private static Level dummyLevel;

    // ---------------------------------------------------- hiding the vanilla body parts a form model covers

    /** head, body, left arm, right arm, left leg, right leg */
    private static final String[] PARTS = {"head", "body", "leftarm", "rightarm", "leftleg", "rightleg"};
    private static final float[][] PART_SIZE = {{8, 8, 8}, {8, 12, 4}, {4, 12, 4}, {4, 12, 4}, {4, 12, 4}, {4, 12, 4}};
    private static final Map<String, boolean[]> COVERED = new HashMap<>();
    private static boolean[] savedVisibility; // non-null between Pre and Post

    /** Which vanilla parts a form's layers replace: a bone named like the part that has a cube about as big as the part. */
    private static boolean[] covered(NntzFormDefs.Layer[] layers) {
        StringBuilder cacheKey = new StringBuilder();
        for (NntzFormDefs.Layer layer : layers) cacheKey.append(layer.geo()).append('|');
        return COVERED.computeIfAbsent(cacheKey.toString(), id -> {
            boolean[] out = new boolean[PARTS.length];
            for (NntzFormDefs.Layer layer : layers) {
                ResourceLocation modelId = new ResourceLocation(NntzMod.MODID, "geo/player/" + layer.geo() + ".geo.json");
                BakedGeoModel model = GeckoLibCache.getBakedModels().get(modelId);
                if (model == null) continue;
                Map<String, GeoBone> bones = new HashMap<>();
                collect(model.topLevelBones(), bones);
                for (int i = 0; i < PARTS.length; i++) {
                    GeoBone bone = bones.get(PARTS[i]);
                    if (bone == null) continue;
                    for (var cube : bone.getCubes()) {
                        double x = cube.size().x, y = cube.size().y, z = cube.size().z;
                        double k = Math.max(x, Math.max(y, z)) <= 1.5 ? 16.0 : 1.0; // size in blocks or in pixels
                        if (x * k >= PART_SIZE[i][0] * 0.85 && y * k >= PART_SIZE[i][1] * 0.85 && z * k >= PART_SIZE[i][2] * 0.85) out[i] = true;
                    }
                }
            }
            return out;
        });
    }

    /**
     * What is drawn over the player: the layers of the current transformation, if any, followed by the worn clothes (chest slot;
     * the boss leggings have no model), which are drawn last so they sit on top. Empty = nothing.
     */
    private static NntzFormDefs.Layer[] layersOf(Player player) {
        NntzFormDefs.Layer[] all = allLayersOf(player);
        if (all.length == 0) return all;
        boolean noEyes = !NntzClientConfig.FORM_EYES.get();
        boolean noMarks = false;
        if (isOwnFirstPerson(player)) { // your own eyes / marks would sit right in front of the camera
            noEyes = true;
            noMarks = true;
        }
        if (!noEyes && !noMarks) return all;
        java.util.List<NntzFormDefs.Layer> kept = new java.util.ArrayList<>(all.length);
        for (NntzFormDefs.Layer layer : all) {
            if (noEyes && isEye(layer)) continue;
            if (noMarks && isMark(layer)) continue;
            kept.add(layer);
        }
        return kept.size() == all.length ? all : kept.toArray(new NntzFormDefs.Layer[0]);
    }

    /** True for the local player while the camera is first person (and no screen, such as the inventory preview, is open). */
    private static boolean isOwnFirstPerson(Player player) {
        Minecraft mc = Minecraft.getInstance();
        return player == mc.player && player == mc.getCameraEntity() && mc.screen == null && mc.options.getCameraType().isFirstPerson();
    }

    /** The eye models of the transformations (olho, olho_escanor, rzeldris2_olho, rzeldris3_olho). */
    private static boolean isEye(NntzFormDefs.Layer layer) {
        return layer.geo().contains("olho");
    }

    /** The mark / crest models (brasao_*, marca_*). */
    private static boolean isMark(NntzFormDefs.Layer layer) {
        return layer.geo().startsWith("brasao") || layer.geo().startsWith("marca");
    }

    private static NntzFormDefs.Layer[] allLayersOf(Player player) {
        NntzFormDefs.Form form = NntzForms.current(player);
        NntzFormDefs.Layer[] formLayers = form != null ? form.layers() : NO_LAYERS;
        net.minecraft.world.item.Item chest = player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).getItem();
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(chest);
        NntzPortDefs.Cloth cloth = key != null && NntzMod.MODID.equals(key.getNamespace()) ? NntzPortDefs.CLOTH_BY_ID.get(key.getPath()) : null;
        if (cloth == null) return formLayers;
        // the transformation's models first, the clothes are drawn over them
        NntzFormDefs.Layer[] all = new NntzFormDefs.Layer[formLayers.length + 1];
        System.arraycopy(formLayers, 0, all, 0, formLayers.length);
        all[formLayers.length] = new NntzFormDefs.Layer(cloth.geo(), cloth.tex());
        return all;
    }

    private static final float CLOTH_INFLATE = 1.04F;

    private static boolean isClothTexture(String tex) {
        for (NntzPortDefs.Cloth c : NntzPortDefs.CLOTHES) if (c.tex().equals(tex)) return true;
        return false;
    }

    private static final NntzFormDefs.Layer[] NO_LAYERS = new NntzFormDefs.Layer[0];

    private static boolean shouldDraw(Player player, NntzFormDefs.Layer[] layers) {
        if (player.isInvisible() || layers.length == 0) return false;
        Pose pose = player.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING; // swimming / gliding / sleeping poses are not handled
    }

    private static ModelPart[] modelParts(PlayerModel<AbstractClientPlayer> m) {
        return new ModelPart[]{m.head, m.hat, m.body, m.jacket, m.leftArm, m.leftSleeve, m.rightArm, m.rightSleeve,
                m.leftLeg, m.leftPants, m.rightLeg, m.rightPants};
    }

    private static void restore(PlayerModel<AbstractClientPlayer> model) {
        if (savedVisibility == null) return;
        ModelPart[] parts = modelParts(model);
        for (int i = 0; i < parts.length; i++) parts[i].visible = savedVisibility[i];
        savedVisibility = null;
    }

    @SubscribeEvent
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        PlayerModel<AbstractClientPlayer> model = event.getRenderer().getModel();
        restore(model); // in case a previous Post never ran
        if (failed) return;
        Player player = event.getEntity();
        if (waterBody(player)) { // Water Form: the vanilla body is hidden, a water copy of it is drawn in Post
            ModelPart[] all = modelParts(model);
            savedVisibility = new boolean[all.length];
            for (int i = 0; i < all.length; i++) {
                savedVisibility[i] = all[i].visible;
                all[i].visible = false;
            }
            return;
        }
        NntzFormDefs.Layer[] layers = layersOf(player);
        if (!shouldDraw(player, layers)) return;
        try {
            boolean[] cov = covered(layers);
            ModelPart[] parts = modelParts(model);
            savedVisibility = new boolean[parts.length];
            for (int i = 0; i < parts.length; i++) savedVisibility[i] = parts[i].visible;
            // parts array is head,hat,body,jacket,leftArm,leftSleeve,rightArm,rightSleeve,leftLeg,leftPants,rightLeg,rightPants
            int[] map = {0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5}; // -> PARTS index
            for (int i = 0; i < parts.length; i++) if (cov[map[i]]) parts[i].visible = false;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        restore(event.getRenderer().getModel());
        if (failed) return;
        Player player = event.getEntity();
        boolean water = waterBody(player);
        NntzFormDefs.Layer[] layers = layersOf(player);
        boolean layered = water ? layers.length > 0 : shouldDraw(player, layers);
        if (water) {
            try {
                // the vanilla parts a form model replaces are not drawn as water: the form's own (water) model takes their place
                renderWater(event, player, layered ? covered(layers) : null);
            } catch (RuntimeException e) {
                fail(e);
                return;
            }
        }
        if (!layered) return;
        try {
            render(event, player, layers, water);
        } catch (RuntimeException e) {
            fail(e); // never crash the client because of a decorative layer
        }
    }

    /** True while the player is in Water Form and in a pose this renderer can redraw (standing / crouching). */
    private static boolean waterBody(Player player) {
        if (player.isInvisible() || !NntzWaterForm.clientActive(player)) return false;
        Pose pose = player.getPose();
        return pose == Pose.STANDING || pose == Pose.CROUCHING;
    }

    /**
     * Water Form: draws the real player model again (same pose, same animation) with the flowing water texture, over the
     * hidden original. The pose stack is set up exactly like the vanilla player renderer does it.
     */
    private static void renderWater(RenderPlayerEvent.Post event, Player player, boolean[] cov) {
        PlayerModel<AbstractClientPlayer> model = event.getRenderer().getModel();
        PoseStack poseStack = event.getPoseStack();
        float bodyYaw = Mth.rotLerp(event.getPartialTick(), player.yBodyRotO, player.yBodyRot);
        RenderType type = NntzWaterOverlay.renderType();
        ModelPart[] parts = modelParts(model);
        boolean[] was = new boolean[parts.length];
        for (int i = 0; i < parts.length; i++) was[i] = parts[i].visible;
        if (cov != null) {
            int[] map = {0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5};
            for (int i = 0; i < parts.length; i++) if (cov[map[i]]) parts[i].visible = false;
        }
        poseStack.pushPose();
        try {
            poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
            poseStack.scale(0.9375F, 0.9375F, 0.9375F);
            poseStack.scale(-1.0F, -1.0F, 1.0F);
            poseStack.translate(0.0F, -1.501F, 0.0F);
            model.renderToBuffer(poseStack, event.getMultiBufferSource().getBuffer(type), event.getPackedLight(), OverlayTexture.NO_OVERLAY, 0.9f, 1.0f, 1.0f, 0.9f);
        } finally {
            poseStack.popPose();
            for (int i = 0; i < parts.length; i++) parts[i].visible = was[i];
        }
    }

    private static void render(RenderPlayerEvent.Post event, Player player, NntzFormDefs.Layer[] layers, boolean water) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (dummy == null || dummyLevel != mc.level) {
            EntityType<NntzEntity> type = NntzMod.MOBS.get(0).type().get();
            dummy = type.create(mc.level);
            dummyLevel = mc.level;
            if (dummy == null) return;
        }
        EntityRenderer<?> er = mc.getEntityRenderDispatcher().getRenderer(dummy);
        if (!(er instanceof GeoRenderer<?>)) return;
        @SuppressWarnings("unchecked")
        GeoRenderer<NntzEntity> renderer = (GeoRenderer<NntzEntity>) (Object) er;

        PlayerModel<AbstractClientPlayer> playerModel = event.getRenderer().getModel();
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource bufferSource = event.getMultiBufferSource();
        float partialTick = event.getPartialTick();

        float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
        // PlayerRenderer draws the body at 0.9375 of the model size, the layers have to match it.
        float scale = 0.9375F;

        ModelPart[] vanilla = {playerModel.head, playerModel.body, playerModel.leftArm, playerModel.rightArm,
                playerModel.leftLeg, playerModel.rightLeg};

        for (NntzFormDefs.Layer layer : layers) {
            ResourceLocation modelId = new ResourceLocation(NntzMod.MODID, "geo/player/" + layer.geo() + ".geo.json");
            BakedGeoModel model = GeckoLibCache.getBakedModels().get(modelId);
            if (model == null) continue;

            // Every bone belongs to one vanilla part (head, body, arm, leg), by name or through its parent.
            Map<GeoBone, Integer> owner = new HashMap<>();
            for (GeoBone top : model.topLevelBones()) assign(top, 1, owner);
            for (GeoBone bone : owner.keySet()) {
                if (bone.getInitialSnapshot() == null) bone.saveInitialSnapshot();
                bone.setRotX(bone.getInitialSnapshot().getRotX());
                bone.setRotY(bone.getInitialSnapshot().getRotY());
                bone.setRotZ(bone.getInitialSnapshot().getRotZ());
            }

            boolean inflate = layers.length > 1 && layer == layers[layers.length - 1] && isClothTexture(layer.tex());
            ResourceLocation tex = new ResourceLocation(NntzMod.MODID, "textures/player/" + layer.tex() + ".png");
            RenderType type = water ? NntzWaterOverlay.renderType() : RenderType.entityTranslucent(tex);

            // One pass per vanilla part: the pass is drawn exactly where that vanilla part is (same pivot, rotation,
            // sneaking offset, arm / leg swing), so the form moves as one with the real body.
            for (int part = 0; part < vanilla.length; part++) {
                boolean any = false;
                for (Map.Entry<GeoBone, Integer> e : owner.entrySet()) {
                    boolean mine = e.getValue() == part;
                    any |= mine;
                    hide(e.getKey(), !mine);
                }
                if (!any) continue;

                ModelPart mp = vanilla[part];
                poseStack.pushPose();
                try { // popped in the finally: an error here must not leave the shared pose stack unbalanced
                poseStack.mulPose(Axis.YP.rotationDegrees(180.0F - bodyYaw));
                poseStack.scale(scale, scale, scale);
                poseStack.scale(-1.0F, -1.0F, 1.0F);
                poseStack.translate(0.0F, -1.501F, 0.0F);
                mp.translateAndRotate(poseStack); // T(current pivot) * rotation
                var rest = mp.getInitialPose();
                poseStack.translate(-rest.x / 16.0F, -rest.y / 16.0F, -rest.z / 16.0F); // ... * T(-rest pivot)
                // back from the vanilla frame (y down, z flipped) into GeckoLib's model space (y up, origin at the feet)
                poseStack.scale(1.0F, -1.0F, -1.0F);
                poseStack.translate(0.0F, -1.501F, 0.0F);
                if (inflate) {
                    // clothes drawn over a transformation: grow a little around the body centre so the two models don't z-fight
                    poseStack.translate(0.0F, 0.9F, 0.0F);
                    poseStack.scale(CLOTH_INFLATE, CLOTH_INFLATE, CLOTH_INFLATE);
                    poseStack.translate(0.0F, -0.9F, 0.0F);
                }
                renderer.reRender(model, poseStack, bufferSource, dummy, type, bufferSource.getBuffer(type),
                        partialTick, event.getPackedLight(), OverlayTexture.NO_OVERLAY, 1, 1, 1, 1);
                } finally {
                    poseStack.popPose();
                }
            }
            for (GeoBone bone : owner.keySet()) hide(bone, false);
        }
    }

    private static java.lang.reflect.Method childrenHidden;
    private static boolean childrenLookedUp;

    /** Hides only this bone's own cubes; its child bones keep rendering (they belong to other vanilla parts). */
    private static void hide(GeoBone bone, boolean hidden) {
        bone.setHidden(hidden);
        if (!childrenLookedUp) {
            childrenLookedUp = true;
            try {
                childrenHidden = GeoBone.class.getMethod("setChildrenHidden", boolean.class);
            } catch (ReflectiveOperationException ignored) {
                // this GeckoLib version has no separate flag: setHidden(boolean) is assumed to leave children alone
            }
        }
        if (childrenHidden != null) {
            try {
                childrenHidden.invoke(bone, false);
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    /** 0 head, 1 body, 2 left arm, 3 right arm, 4 left leg, 5 right leg; -1 = no vanilla part of that name. */
    private static int partOf(String name) {
        String k = key(name);
        if (k.startsWith("head") || k.startsWith("hat")) return 0;
        if (k.startsWith("leftarm") || k.startsWith("leftsleeve") || k.startsWith("leftitem")) return 2;
        if (k.startsWith("rightarm") || k.startsWith("rightsleeve") || k.startsWith("rightitem")) return 3;
        if (k.startsWith("leftleg") || k.startsWith("leftpants")) return 4;
        if (k.startsWith("rightleg") || k.startsWith("rightpants")) return 5;
        if (k.startsWith("body") || k.startsWith("jacket")) return 1;
        return -1;
    }

    private static void assign(GeoBone bone, int inherited, Map<GeoBone, Integer> out) {
        int own = partOf(bone.getName());
        int part = own >= 0 ? own : inherited;
        out.put(bone, part);
        for (GeoBone child : bone.getChildBones()) assign(child, part, out);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static void collect(List<GeoBone> bones, Map<String, GeoBone> out) {
        for (GeoBone b : bones) {
            out.putIfAbsent(key(b.getName()), b);
            collect(b.getChildBones(), out);
        }
    }
}
