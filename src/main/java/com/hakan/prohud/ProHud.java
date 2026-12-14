package com.hakan.prohud;

import com.hakan.prohud.mixin.GameRendererInvoker;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayDeque;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;

public class ProHud implements ClientModInitializer {
    private static final int WHITE = 0xFFFFFFFF, RED = 0xFFFF3030, GREEN = 0xFF40FF60, YELLOW = 0xFFFFD030;
    private final ArrayDeque<Long> clicks = new ArrayDeque<>();
    private boolean wasClicking;
    private int combo, lastHurt;
    private long lastHit, targetTime;
    private Player target;
    private float shownHealth;
    private int blur = 1; // 0 kapalı, 1 hafif, 2 orta, 3 güçlü
    private boolean hud = true;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("prohud", "main"));
        KeyMapping blurKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.prohud.blur", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, category));
        KeyMapping hudKey = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.prohud.hud", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, category));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (hudKey.consumeClick()) hud = !hud;
            while (blurKey.consumeClick()) {
                blur = (blur + 1) % 4;
                String[] names = {"Kapalı", "Hafif", "Orta", "Güçlü"};
                if (mc.player != null) mc.player.displayClientMessage(Component.literal("Motion blur: " + names[blur]), true);
            }
            if (mc.level == null) return;
            Identifier current = mc.gameRenderer.currentPostEffect();
            boolean ours = current != null && current.getNamespace().equals("prohud");
            if (blur > 0 && (current == null || ours)) {
                Identifier wanted = Identifier.fromNamespaceAndPath("prohud", "motion_blur_" + blur);
                if (!wanted.equals(current)) ((GameRendererInvoker) mc.gameRenderer).prohud$setPostEffect(wanted);
            } else if (blur == 0 && ours) {
                mc.gameRenderer.clearPostEffect();
            }
        });

        // Sadece bilgi gösterir: vurduğun oyuncuyu ve kombonu kaydeder.
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && entity instanceof Player victim) {
                target = victim;
                targetTime = System.currentTimeMillis();
                if (player.getAttackStrengthScale(0.5f) > 0.9f) {
                    combo++;
                    lastHit = targetTime;
                }
            }
            return InteractionResult.PASS;
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("prohud", "hud"), (g, delta) -> render(g));
    }

    private void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Player p = mc.player;
        if (p == null || mc.options.hideGui || !hud) return;
        int w = g.guiWidth(), h = g.guiHeight();
        long now = System.currentTimeMillis();

        boolean down = mc.mouseHandler.isLeftPressed();
        if (down && !wasClicking) clicks.add(now);
        wasClicking = down;
        while (!clicks.isEmpty() && now - clicks.peek() > 1000) clicks.poll();
        if (p.hurtTime > lastHurt || now - lastHit > 3000) combo = 0;
        lastHurt = p.hurtTime;

        Player aimed = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player t && !t.isInvisible() ? t : null;
        if (aimed != null) {
            target = aimed;
            targetTime = now;
        }
        if (target != null && now - targetTime < 5000 && target.isAlive() && !target.isInvisible() && target.level() == p.level()) {
            targetPanel(g, mc, p, target);
        }

        var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.getUUID());
        g.drawString(mc.font, "FPS " + mc.getFps() + "  Ping " + (info == null ? 0 : info.getLatency()) + "  CPS " + clicks.size(), 5, 67, 0xFFD0D0D0);
        key(g, mc, "W", 23, 79, mc.options.keyUp.isDown());
        key(g, mc, "A", 5, 97, mc.options.keyLeft.isDown());
        key(g, mc, "S", 23, 97, mc.options.keyDown.isDown());
        key(g, mc, "D", 41, 97, mc.options.keyRight.isDown());
        key(g, mc, "L", 5, 115, down);
        key(g, mc, "␣", 23, 115, mc.options.keyJump.isDown());
        key(g, mc, "R", 41, 115, mc.options.keyUse.isDown());

        // Kendi zırhın ve totemlerin: hotbar'ın sağında
        int x = w / 2 + 98;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            item(g, mc, p.getItemBySlot(slot), x, h - 19);
            x += 18;
        }
        int totems = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.TOTEM_OF_UNDYING)) totems += s.getCount();
        }
        if (totems > 0) {
            g.renderItem(new ItemStack(Items.TOTEM_OF_UNDYING), x, h - 19);
            g.drawString(mc.font, "x" + totems, x + 17, h - 14, totems == 1 ? RED : WHITE);
        }

        if (!mc.options.getCameraType().isFirstPerson()) return;
        int cx = (w - 15) / 2 + 7, cy = (h - 15) / 2 + 7;
        float charge = p.getAttackStrengthScale(0f);
        if (charge < 1f) {
            g.fill(cx - 8, cy + 10, cx + 9, cy + 11, 0x80000000);
            g.fill(cx - 8, cy + 10, cx - 8 + (int) (17 * charge), cy + 11, YELLOW);
        }
        if (combo > 1) g.drawCenteredString(mc.font, combo + " KOMBO", cx, cy - 20, YELLOW);
        if (aimed != null) {
            g.fill(cx - 4, cy, cx + 5, cy + 1, RED);
            g.fill(cx, cy - 4, cx + 1, cy + 5, RED);
            if (aimed.isBlocking()) g.drawCenteredString(mc.font, "KALKAN!", cx, cy + 14, RED);
        }
    }

    private void targetPanel(GuiGraphics g, Minecraft mc, Player p, Player t) {
        g.fill(5, 5, 137, 62, 0x90101018);
        g.fill(5, 5, 7, 62, t.isBlocking() ? RED : 0xFF40D0FF);
        if (t instanceof AbstractClientPlayer a) PlayerFaceRenderer.draw(g, a.getSkin(), 11, 9, 24);
        g.drawString(mc.font, t.getName().getString(), 40, 9, WHITE);
        g.drawString(mc.font, String.format("%.1f❤  %.1f blok", (t.getHealth() + t.getAbsorptionAmount()) / 2f, p.distanceTo(t)), 40, 20, 0xFFD0D0D0);
        float ratio = Mth.clamp(t.getHealth() / t.getMaxHealth(), 0f, 1f);
        shownHealth += (ratio - shownHealth) * 0.15f;
        g.fill(40, 31, 132, 35, 0x80000000);
        g.fill(40, 31, 40 + (int) (92 * shownHealth), 35, 0xFF000000 | Mth.hsvToRgb(ratio / 3f, 0.75f, 0.95f));
        g.fill(40, 36, 40 + (int) (92 * Mth.clamp(t.getAbsorptionAmount() / t.getMaxHealth(), 0f, 1f)), 37, YELLOW);
        int x = 11;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            item(g, mc, t.getItemBySlot(slot), x, 42);
            x += 21;
        }
    }

    private void item(GuiGraphics g, Minecraft mc, ItemStack s, int x, int y) {
        if (s.isEmpty()) return;
        g.renderItem(s, x, y);
        g.renderItemDecorations(mc.font, s, x, y);
    }

    private void key(GuiGraphics g, Minecraft mc, String label, int x, int y, boolean pressed) {
        g.fill(x, y, x + 16, y + 16, pressed ? 0xB0FFFFFF : 0x60000000);
        g.drawCenteredString(mc.font, label, x + 8, y + 4, pressed ? 0xFF000000 : WHITE);
    }
}
