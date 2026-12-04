package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzAngelData;
import com.nanatsu.nntz.NntzAngelNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The guardian angel menu (H). It only draws what the server last told it ({@link NntzAngelNet#clientState()}) and sends actions back;
 * every decision (does she answer, does she leave...) is made on the server.
 */
public class NntzAngelScreen extends Screen {
    private static final int BTN_H = 20;
    private static final int GAP = 4;
    private static final int COL_W = 150;

    private int seenVersion = -1;

    public NntzAngelScreen() {
        super(Component.translatable("screen.nntz.angel.title"));
    }

    private static void send(int action, int arg) {
        PacketDistributor.sendToServer(new NntzAngelNet.ActionPayload(action, arg));
    }

    @Override
    protected void init() {
        seenVersion = NntzAngelNet.clientVersion();
        NntzAngelNet.State s = NntzAngelNet.clientState();
        int bondLevel = NntzAngelData.levelOf(s.bond());
        int left = this.width / 2 - COL_W - GAP;
        int right = this.width / 2 + GAP;
        int top = Math.max(8, this.height / 2 - 104);
        int y = top + 62;

        // ---- left column: her and you
        Button pray = addRenderableWidget(Button.builder(Component.translatable(s.prayed() ? "screen.nntz.angel.pray" : "screen.nntz.angel.pray_first"),
                b -> send(NntzAngelNet.A_PRAY, 0)).bounds(left, y, COL_W, BTN_H).build());
        pray.setTooltip(Tooltip.create(Component.translatable("screen.nntz.angel.pray.tip")));
        if (s.prayed() && s.prayerSeconds() > 0) {
            pray.setMessage(Component.translatable("screen.nntz.angel.pray_wait", s.prayerSeconds()));
        }
        y += BTN_H + GAP;

        Button call = addRenderableWidget(Button.builder(Component.translatable(s.present() ? "screen.nntz.angel.dismiss" : "screen.nntz.angel.summon"),
                b -> send(s.present() ? NntzAngelNet.A_DISMISS : NntzAngelNet.A_SUMMON, 0)).bounds(left, y, COL_W, BTN_H).build());
        call.setTooltip(Tooltip.create(Component.translatable(s.servant() ? "screen.nntz.angel.call.tip_servant" : "screen.nntz.angel.call.tip_guardian")));
        y += BTN_H + GAP;

        Button role = addRenderableWidget(Button.builder(Component.translatable("screen.nntz.angel.role",
                Component.translatable(s.servant() ? "screen.nntz.angel.role.servant" : "screen.nntz.angel.role.guardian")),
                b -> send(NntzAngelNet.A_TOGGLE_ROLE, 0)).bounds(left, y, COL_W, BTN_H).build());
        boolean creativePlayer = Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative();
        role.active = creativePlayer; // the role can only be changed in creative
        role.setTooltip(Tooltip.create(Component.translatable(creativePlayer ? "screen.nntz.angel.role.tip" : "screen.nntz.angel.role.locked")));
        y += BTN_H + GAP;

        Button auto = addRenderableWidget(Button.builder(Component.translatable("screen.nntz.angel.auto",
                Component.translatable(s.auto() ? "screen.nntz.angel.on" : "screen.nntz.angel.off")),
                b -> send(NntzAngelNet.A_TOGGLE_AUTO, 0)).bounds(left, y, COL_W, BTN_H).build());
        auto.setTooltip(Tooltip.create(Component.translatable("screen.nntz.angel.auto.tip")));
        y += BTN_H + GAP;

        // which angel
        boolean end = s.variant() == 1;
        int lvl = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.experienceLevel : 0;
        if (s.archangelUnlocked()) {
            Button which = addRenderableWidget(Button.builder(Component.translatable(end ? "screen.nntz.angel.variant.end" : "screen.nntz.angel.variant.base"),
                    b -> send(NntzAngelNet.A_SET_VARIANT, end ? 0 : 1)).bounds(left, y, COL_W, BTN_H).build());
            which.setTooltip(Tooltip.create(Component.translatable("screen.nntz.angel.variant.tip")));
        } else {
            Button unlock = addRenderableWidget(Button.builder(Component.translatable("screen.nntz.angel.unlock", s.unlockLevel()),
                    b -> send(NntzAngelNet.A_UNLOCK, 0)).bounds(left, y, COL_W, BTN_H).build());
            unlock.active = lvl >= s.unlockLevel() || (Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative());
            unlock.setTooltip(Tooltip.create(Component.translatable("screen.nntz.angel.unlock.tip", s.unlockLevel())));
        }
        y += BTN_H + GAP;

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(left, y + 6, COL_W, BTN_H).build());

        // ---- right column: her abilities (only the ones this angel really has)
        int ry = top + 62;
        for (NntzAngelData.Ability ab : NntzAngelData.ABILITIES) {
            int bit = 1 << ab.ordinal();
            if ((s.availMask() & bit) == 0) continue;
            boolean locked = bondLevel < ab.minBond;
            int cd = s.cooldownSeconds()[ab.ordinal()];
            Component label = Component.translatable("angel.nntz.ability." + ab.id);
            if (locked) label = Component.translatable("screen.nntz.angel.ability_locked", label, ab.minBond);
            else if (cd > 0) label = Component.translatable("screen.nntz.angel.ability_cd", label, cd);
            Button cast = addRenderableWidget(Button.builder(label, b -> send(NntzAngelNet.A_CAST, ab.ordinal()))
                    .bounds(right, ry, COL_W - 44, BTN_H).build());
            cast.active = !locked && cd == 0;
            cast.setTooltip(Tooltip.create(Component.translatable("angel.nntz.ability." + ab.id + ".tip")));
            boolean on = (s.autoMask() & bit) != 0;
            Button toggle = addRenderableWidget(Button.builder(Component.translatable(on ? "screen.nntz.angel.auto_short_on" : "screen.nntz.angel.auto_short_off"),
                    b -> send(NntzAngelNet.A_TOGGLE_ABILITY, ab.ordinal())).bounds(right + COL_W - 40, ry, 40, BTN_H).build());
            toggle.active = !locked;
            toggle.setTooltip(Tooltip.create(Component.translatable("screen.nntz.angel.auto_short.tip")));
            ry += BTN_H + GAP;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (NntzAngelNet.clientVersion() != seenVersion) { // the server sent a new state
            this.clearWidgets();
            this.init();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // background + buttons first, the texts go on top
        NntzAngelNet.State s = NntzAngelNet.clientState();
        int bond = s.bond();
        int level = NntzAngelData.levelOf(bond);
        int cx = this.width / 2;
        int top = Math.max(8, this.height / 2 - 104);

        g.drawCenteredString(this.font, this.title, cx, top, 0xFFF2D27A);
        Component status = Component.translatable(!s.prayed() ? "screen.nntz.angel.status.unknown"
                : s.present() ? "screen.nntz.angel.status.present" : "screen.nntz.angel.status.watching");
        g.drawCenteredString(this.font, status, cx, top + 14, 0xFFFFFFFF);
        g.drawCenteredString(this.font, Component.translatable("screen.nntz.angel.bond", level, NntzAngelData.MAX_LEVEL), cx, top + 26, 0xFFE8DCA8);

        // bond bar
        int barW = 200;
        int bx = cx - barW / 2;
        int by = top + 39;
        float frac = 1.0F;
        if (level < NntzAngelData.MAX_LEVEL) {
            int lo = NntzAngelData.THRESHOLDS[level];
            int hi = NntzAngelData.THRESHOLDS[level + 1];
            frac = Mth.clamp((bond - lo) / (float) (hi - lo), 0.0F, 1.0F);
        }
        g.fill(bx - 1, by - 1, bx + barW + 1, by + 7, 0xFF000000);
        g.fill(bx, by, bx + barW, by + 6, 0xFF3A3A3A);
        g.fill(bx, by, bx + (int) (barW * frac), by + 6, 0xFFF2D27A);

        // headline over the abilities column
        g.drawString(this.font, Component.translatable("screen.nntz.angel.abilities"), cx + 4, top + 51, 0xFFB9B9B9, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (NntzAngelKeys.OPEN.matches(keyCode, scanCode)) { // the same key closes it
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
