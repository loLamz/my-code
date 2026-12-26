package dev.misha.gillacraft.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import dev.misha.gillacraft.ApeState;
import dev.misha.gillacraft.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** "What colour are you?" Shown to everyone when they join. */
public final class ColorScreen extends Screen {
    private static final int BOX = 104, HUE = 14;
    private static final int[] PRESETS = {0xE23B32, 0xF07A1E, 0xF5CC2A, 0x5CC63A, 0x1FA08A, 0x35A4EA, 0x3850D8, 0x8A3FD4, 0xEE6FB6, 0x7A4A2A, 0xF2F2F2, 0x2B2B30};

    private final ApeState preview = new ApeState();
    private final long opened = Util.getMillis();
    private float hue, saturation, value;
    private int left, top, dragging; // 1 = square, 2 = hue bar
    private EditBox hex;

    public ColorScreen(int color) {
        super(Component.translatable("gillacraft.color.title"));
        set(color);
    }

    private void set(int rgb) {
        float[] hsb = java.awt.Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
        if (hsb[1] > 0 && hsb[2] > 0) hue = hsb[0]; // greys have no hue, keep the slider where it was
        saturation = hsb[1];
        value = hsb[2];
        preview.color = rgb & 0xFFFFFF;
        if (hex != null && !hex.isFocused()) hex.setValue(String.format("%06X", preview.color));
    }

    private void fromSliders() {
        int keepHue = Mth.hsvToRgb(Math.min(hue, 0.9999F), saturation, value) & 0xFFFFFF;
        preview.color = keepHue;
        hex.setFocused(false);
        hex.setValue(String.format("%06X", keepHue));
    }

    @Override
    protected void init() {
        left = width / 2 - 12;
        top = Math.max(30, height / 2 - 90);
        hex = new EditBox(font, left, top + BOX + 44, 58, 16, Component.translatable("gillacraft.color.hex"));
        hex.setMaxLength(6);
        hex.setFilter(s -> s.matches("[0-9a-fA-F]*"));
        hex.setValue(String.format("%06X", preview.color));
        hex.setResponder(s -> { if (hex.isFocused() && s.length() == 6) set(Integer.parseInt(s, 16)); });
        addRenderableWidget(hex);
        addRenderableWidget(Button.builder(Component.translatable("gillacraft.color.done"), b -> onClose()).bounds(left + 64, top + BOX + 42, BOX + HUE + 6 - 64, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.pose().pushPose();
        g.pose().translate(width / 2F, top - 20, 0);
        g.pose().scale(1.4F, 1.4F, 1);
        g.drawCenteredString(font, title, 0, 0, 0xFFFFFF);
        g.pose().popPose();

        // saturation across, brightness down
        g.fill(left - 1, top - 1, left + BOX + 1, top + BOX + 1, 0xFF000000);
        for (int x = 0; x < BOX; x++) g.fillGradient(left + x, top, left + x + 1, top + BOX, 0xFF000000 | Mth.hsvToRgb(Math.min(hue, 0.9999F), x / (BOX - 1F), 1), 0xFF000000);
        int hx = left + BOX + 6;
        g.fill(hx - 1, top - 1, hx + HUE + 1, top + BOX + 1, 0xFF000000);
        for (int y = 0; y < BOX; y++) g.fill(hx, top + y, hx + HUE, top + y + 1, 0xFF000000 | Mth.hsvToRgb(y / (float) BOX, 1, 1));
        int cx = left + Math.round(saturation * (BOX - 1)), cy = top + Math.round((1 - value) * (BOX - 1)), hy = top + Math.round(hue * (BOX - 1));
        g.renderOutline(cx - 3, cy - 3, 7, 7, 0xFF000000);
        g.renderOutline(cx - 2, cy - 2, 5, 5, 0xFFFFFFFF);
        g.renderOutline(hx - 2, hy - 2, HUE + 4, 5, 0xFF000000);
        g.renderOutline(hx - 1, hy - 1, HUE + 2, 3, 0xFFFFFFFF);
        for (int i = 0; i < PRESETS.length; i++) {
            int x = presetX(i), y = presetY(i);
            g.fill(x, y, x + 17, y + 14, PRESETS[i] == preview.color ? 0xFFFFFFFF : 0xFF000000);
            g.fill(x + 1, y + 1, x + 16, y + 13, 0xFF000000 | PRESETS[i]);
        }
        ape(g, width / 2 - 88, top + BOX + 50, 118);
    }

    private int presetX(int i) { return left + i % 6 * 21; }
    private int presetY(int i) { return top + BOX + 6 + i / 6 * 17; }

    private void ape(GuiGraphics g, int x, int y, float size) {
        g.flush();
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 150);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(8));
        pose.mulPose(Axis.YP.rotationDegrees(25 + 35 * Mth.sin((Util.getMillis() - opened) / 1400F)));
        Lighting.setupForEntityInInventory();
        ApeRenderer.resting(pose, g.bufferSource().getBuffer(Mesh.TYPE), preview, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (super.mouseClicked(x, y, button)) return true;
        for (int i = 0; i < PRESETS.length; i++)
            if (x >= presetX(i) && x < presetX(i) + 17 && y >= presetY(i) && y < presetY(i) + 14) {
                hex.setFocused(false);
                set(PRESETS[i]);
                return true;
            }
        if (y < top - 3 || y > top + BOX + 3) return false;
        dragging = x >= left - 3 && x <= left + BOX + 2 ? 1 : x > left + BOX + 3 && x <= left + BOX + HUE + 9 ? 2 : 0;
        return dragging != 0 && mouseDragged(x, y, button, 0, 0);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        float v = (float) Mth.clamp((y - top) / (BOX - 1), 0, 1);
        if (dragging == 1) {
            saturation = (float) Mth.clamp((x - left) / (BOX - 1), 0, 1);
            value = 1 - v;
        } else if (dragging == 2) hue = v;
        else return super.mouseDragged(x, y, button, dx, dy);
        fromSliders();
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = 0;
        return super.mouseReleased(x, y, button);
    }

    /** Escape counts as "yes, this one": nobody gets stuck without a colour. */
    @Override
    public void onClose() {
        ClientPlayNetworking.send(new Net.PickColor(preview.color));
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
