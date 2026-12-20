package org.mtr.catenarytool.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.mtr.catenarytool.client.screen.EditorScreen;
import org.mtr.catenarytool.client.screen.MapScreen;
import org.mtr.catenarytool.client.screen.SettingsScreen;
import org.mtr.catenarytool.compat.ModCompatibility;

/**
 * 客户端入口方法，供物品右键与快捷键调用。
 */
public final class ClientHooks {

    private static volatile ModCompatibility.Report compatibility = ModCompatibility.check();

    private ClientHooks() {
    }

    public static void refreshCompatibility() {
        compatibility = ModCompatibility.check();
    }

    public static ModCompatibility.Report compatibility() {
        return compatibility;
    }

    public static void openSettings() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }
        Screen parent = client.currentScreen == null ? null : client.currentScreen;
        if (parent instanceof SettingsScreen) {
            return;
        }
        client.setScreen(new SettingsScreen(parent instanceof MapScreen ? null : parent));
    }

    public static void toggleEditor() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null) {
            return;
        }
        boolean enabled = EditorState.toggle();
        if (enabled) {
            if (!(client.currentScreen instanceof EditorScreen)) {
                client.setScreen(new EditorScreen(null));
            }
            client.inGameHud.setOverlayMessage(Text.translatable("message.mtr_catenary_tool.editor_on"), false);
            return;
        }
        if (client.currentScreen instanceof EditorScreen) {
            client.setScreen(null);
        }
        boolean saved = EditorState.saveDraft();
        Text message = Text.translatable(saved
                ? "message.mtr_catenary_tool.editor_off_saved"
                : "message.mtr_catenary_tool.editor_off_save_failed");
        client.inGameHud.setOverlayMessage(message, false);
    }

    public static void toggleMap() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }
        if (client.currentScreen instanceof MapScreen) {
            client.setScreen(null);
            return;
        }
        boolean enabled = EditorState.toggleMapPreview();
        if (enabled) {
            client.setScreen(new MapScreen());
        } else if (client.currentScreen == null) {
            client.inGameHud.setOverlayMessage(Text.translatable("message.mtr_catenary_tool.map_off"), false);
        }
    }
}
