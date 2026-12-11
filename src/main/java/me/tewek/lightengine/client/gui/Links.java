package me.tewek.lightengine.client.gui;

import com.mojang.blaze3d.Blaze3D;

import java.net.URI;

/**
 * Project page links shown in the editor. No networking: each button only
 * asks the OS to open the URL in the default browser.
 */
public final class Links {
    private Links() {
    }

    public static final String GITHUB = "https://github.com/tewek444/Light-Engine/releases/latest";
    public static final String MODRINTH = "https://modrinth.com/mod/light-engine/versions?g=26.3&l=fabric";
    public static final String CURSEFORGE = "https://www.curseforge.com/minecraft/mc-mods/light-engine";
    public static final String ISSUES = "https://github.com/tewek444/Light-Engine/issues";

    public static void open(String url) {
        Blaze3D.openUri(URI.create(url));
    }
}
