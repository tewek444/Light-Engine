package me.tewek.lightengine.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Square icon button: same frame/click/sound behavior as {@link LeButton},
 * with a pixel icon instead of a label.
 */
public class LeIconButton extends LeButton {
    /** Draws a glyph in an s*s box at (x, y). */
    public interface Icon {
        void draw(GuiGraphics graphics, int x, int y, int size);
    }

    private final Icon icon;

    public LeIconButton(int x, int y, int size, Icon icon, Press onPress) {
        super(x, y, size, size, Component.empty(), onPress);
        this.icon = icon;
    }


    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.hovered = this.isMouseOver(mouseX, mouseY);
        int bg = !this.active ? LeTheme.BTN_DISABLED : this.hovered ? LeTheme.BTN_HOVER : LeTheme.BTN_BG;
        LeTheme.frame(graphics, this.x, this.y, this.width, this.height, bg, LeTheme.BTN_BORDER);
        int s = 12;
        int ix = this.x + (this.width - s) / 2;
        int iy = this.y + (this.height - s) / 2;
        this.icon.draw(graphics, ix, iy, s);

    }

    /** Gear glyph, 12x12: six teeth at 60 degrees, dark hub. */
    public static void drawGear(GuiGraphics graphics, int x, int y, int s) {
        int c = LeTheme.TEXT;
        graphics.fill(x + 3, y + 4, x + 9, y + 8, c);
        graphics.fill(x + 4, y + 3, x + 8, y + 9, c);
        graphics.fill(x + 5, y + 1, x + 7, y + 3, c);
        graphics.fill(x + 5, y + 9, x + 7, y + 11, c);
        graphics.fill(x + 9, y + 3, x + 11, y + 5, c);
        graphics.fill(x + 9, y + 7, x + 11, y + 9, c);
        graphics.fill(x + 1, y + 7, x + 3, y + 9, c);
        graphics.fill(x + 1, y + 3, x + 3, y + 5, c);
        graphics.fill(x + 5, y + 5, x + 7, y + 7, 0xFF101014);
    }

    /** X glyph, 12x12: single-pixel diagonals, exactly centered. */
    public static void drawCross(GuiGraphics graphics, int x, int y, int s) {
        int c = LeTheme.TEXT;
        for (int i = 0; i < 8; i++) {
            graphics.fill(x + 2 + i, y + 2 + i, x + 3 + i, y + 3 + i, c);
            graphics.fill(x + 9 - i, y + 2 + i, x + 10 - i, y + 3 + i, c);
        }
    }

    /** Chevron up (collapse), 12x12. */
    public static void drawChevronUp(GuiGraphics graphics, int x, int y, int s) {
        int cx = x + s / 2;
        int c = LeTheme.TEXT;
        graphics.fill(cx - 1, y + 4, cx + 1, y + 6, c);
        graphics.fill(cx - 3, y + 6, cx - 1, y + 8, c);
        graphics.fill(cx + 1, y + 6, cx + 3, y + 8, c);
    }

    /** Chevron down (expand), 12x12. */
    public static void drawChevronDown(GuiGraphics graphics, int x, int y, int s) {
        int cx = x + s / 2;
        int c = LeTheme.TEXT;
        graphics.fill(cx - 3, y + 4, cx - 1, y + 6, c);
        graphics.fill(cx + 1, y + 4, cx + 3, y + 6, c);
        graphics.fill(cx - 1, y + 6, cx + 1, y + 8, c);
    }

    /** External-link glyph, 12x12: open box with an arrow leaving it. */
    public static void drawLink(GuiGraphics graphics, int x, int y, int s) {
        int c = LeTheme.TEXT;
        graphics.fill(x + 1, y + 3, x + 6, y + 4, c);
        graphics.fill(x + 1, y + 10, x + 9, y + 11, c);
        graphics.fill(x + 1, y + 3, x + 2, y + 11, c);
        graphics.fill(x + 8, y + 6, x + 9, y + 11, c);
        for (int i = 0; i < 5; i++) {
            graphics.fill(x + 5 + i, y + 6 - i, x + 6 + i, y + 7 - i, c);
        }
        graphics.fill(x + 7, y + 1, x + 11, y + 2, c);
        graphics.fill(x + 10, y + 1, x + 11, y + 5, c);
    }

    /** Real site logos, 16x16 PNGs under assets/lightengine/textures/gui/. */
    private static final ResourceLocation TEX_GITHUB =
            ResourceLocation.fromNamespaceAndPath("lightengine", "textures/gui/link_github.png");
    private static final ResourceLocation TEX_MODRINTH =
            ResourceLocation.fromNamespaceAndPath("lightengine", "textures/gui/link_modrinth.png");
    private static final ResourceLocation TEX_CURSEFORGE =
            ResourceLocation.fromNamespaceAndPath("lightengine", "textures/gui/link_curseforge.png");

    public static void drawGitHub(GuiGraphics graphics, int x, int y, int s) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        graphics.blit(TEX_GITHUB, x, y, 0, 0, 16, 16, 16, 16);
    }

    public static void drawModrinth(GuiGraphics graphics, int x, int y, int s) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        graphics.blit(TEX_MODRINTH, x, y, 0, 0, 16, 16, 16, 16);
    }

    public static void drawCurseForge(GuiGraphics graphics, int x, int y, int s) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        graphics.blit(TEX_CURSEFORGE, x, y, 0, 0, 16, 16, 16, 16);
    }

    /** Copy glyph, 12x12: two overlapping page outlines. */
    public static void drawCopy(GuiGraphics graphics, int x, int y, int s) {
        int c = LeTheme.TEXT;
        graphics.fill(x + 4, y + 1, x + 10, y + 2, c);
        graphics.fill(x + 4, y + 1, x + 5, y + 8, c);
        graphics.fill(x + 9, y + 1, x + 10, y + 8, c);
        graphics.fill(x + 4, y + 7, x + 10, y + 8, c);
        graphics.fill(x + 1, y + 4, x + 7, y + 5, c);
        graphics.fill(x + 1, y + 10, x + 7, y + 11, c);
        graphics.fill(x + 1, y + 4, x + 2, y + 11, c);
        graphics.fill(x + 6, y + 4, x + 7, y + 11, c);
    }


    public static void renderTooltip(GuiGraphics graphics, Font font, int mouseX, int mouseY,
                                     int screenW, int screenH, Component text) {
        String raw = text.getString();
        int w = Math.max(font.width(raw), 8) + 10;
        int h = 18;
        int tx = Math.min(mouseX + 12, screenW - w - 4);
        int ty = Math.min(mouseY + 12, screenH - h - 4);
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        LeTheme.frame(graphics, tx, ty, w, h, 0xF0101014, LeTheme.PANEL_BORDER);
        graphics.drawString(font, raw, tx + 5, ty + 5, LeTheme.TEXT);
        graphics.pose().popPose();
    }
}
