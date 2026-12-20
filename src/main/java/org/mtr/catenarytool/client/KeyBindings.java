package org.mtr.catenarytool.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

/**
 * alt+r 设置，alt+f7 编辑模式，alt+m 地图俯视预览。
 */
public final class KeyBindings {

    private static final String CATEGORY = "key.categories.mtr_catenary_tool";
    private static KeyBinding settingsKey;
    private static KeyBinding editorKey;
    private static KeyBinding mapKey;

    private KeyBindings() {
    }

    public static void register() {
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.mtr_catenary_tool.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY));
        editorKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.mtr_catenary_tool.editor", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, CATEGORY));
        mapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.mtr_catenary_tool.map", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (settingsKey.wasPressed()) {
                if (altDown(client)) {
                    ClientHooks.openSettings();
                }
            }
            while (editorKey.wasPressed()) {
                if (altDown(client)) {
                    ClientHooks.toggleEditor();
                }
            }
            while (mapKey.wasPressed()) {
                if (altDown(client)) {
                    ClientHooks.toggleMap();
                }
            }
        });
    }

    private static boolean altDown(MinecraftClient client) {
        return InputUtil.isKeyPressed(client.getWindow().getHandle(), GLFW.GLFW_KEY_LEFT_ALT)
                || InputUtil.isKeyPressed(client.getWindow().getHandle(), GLFW.GLFW_KEY_RIGHT_ALT);
    }
}
