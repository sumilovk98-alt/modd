package ru.swap;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.Random;

/**
 * Кнопка: надеть "Талисман Вихря" в левую руку.
 * Как только талисман пропал из левой руки (убрал любой другой автосвап или вы сами),
 * мод сам ставит его в HOME_SLOT, меняя местами с тем, что там лежит.
 * Другие предметы в руку мод не берёт.
 */
public class TalismanSwap implements ClientModInitializer {
    // id слота в PlayerScreenHandler: 9-35 инвентарь, 36-44 хотбар
    // 31 = нижний ряд инвентаря, 5-й слот (над 5-м слотом хотбара)
    private static final int HOME_SLOT = 31;
    private static final int OFFHAND_BUTTON = 40;
    private static final String NAME = "талисман вихря";

    private static KeyBinding key;
    private final Random rnd = new Random();
    private final ArrayDeque<int[]> queue = new ArrayDeque<>(); // {slot, button, 0=PICKUP|1=SWAP}
    private int delay = 0;
    private boolean wasInOffhand = false;
    private boolean returnPending = false;
    private int retries = 0;

    @Override
    public void onInitializeClient() {
        key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.talismanswap.swap", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.talismanswap"));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private static boolean isTalisman(ItemStack s) {
        return !s.isEmpty() && s.getName().getString().toLowerCase().contains(NAME);
    }

    private static ItemStack at(ClientPlayerEntity p, int slotId) {
        return p.playerScreenHandler.getSlot(slotId).getStack();
    }

    private void click(MinecraftClient mc, int slot, int button, SlotActionType type) {
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, slot, button, type, mc.player);
        delay = 2 + rnd.nextInt(3); // 2-4 тика между кликами
    }

    private void tick(MinecraftClient mc) {
        if (mc.player == null || mc.interactionManager == null) { queue.clear(); return; }
        ClientPlayerEntity p = mc.player;

        // Следим за левой рукой: талисман был и пропал -> надо вернуть на место
        boolean inOff = isTalisman(p.getOffHandStack());
        if (wasInOffhand && !inOff) {
            returnPending = true;
            retries = 20;
            delay = Math.max(delay, 3 + rnd.nextInt(4)); // даём другому автосвапу закончить
        }
        wasInOffhand = inOff;

        // Начатую последовательность доводим до конца (чтобы предмет не завис на курсоре)
        if (!queue.isEmpty()) {
            if (delay > 0) { delay--; return; }
            int[] s = queue.poll();
            click(mc, s[0], s[1], s[2] == 1 ? SlotActionType.SWAP : SlotActionType.PICKUP);
            return;
        }

        if (mc.currentScreen != null) { while (key.wasPressed()) { } return; }
        if (delay > 0) { delay--; return; }

        // Автовозврат в HOME_SLOT (с обменом местами, даже если слот занят)
        if (returnPending) {
            if (inOff) { returnPending = false; return; }
            if (!p.playerScreenHandler.getCursorStack().isEmpty()) {
                if (--retries <= 0) returnPending = false;
                delay = 2;
                return;
            }
            int x = -1;
            for (int i = 9; i <= 44; i++) if (isTalisman(at(p, i))) { x = i; break; }
            returnPending = false;
            if (x == -1 || x == HOME_SLOT) return;
            if (x >= 36) {
                // талисман в хотбаре: один клик SWAP с HOME_SLOT
                click(mc, HOME_SLOT, x - 36, SlotActionType.SWAP);
            } else {
                // обмен через курсор: взять талисман, поставить в HOME, вернуть чужой предмет на старое место
                click(mc, x, 0, SlotActionType.PICKUP);
                queue.add(new int[]{HOME_SLOT, 0, 0});
                queue.add(new int[]{x, 0, 0});
            }
            return;
        }

        if (!key.wasPressed()) return;
        while (key.wasPressed()) { }

        if (inOff) {
            // Убрать вручную: в HOME_SLOT, если там пусто (иначе подхватит автовозврат/ничего не берём в руку)
            if (at(p, HOME_SLOT).isEmpty()) click(mc, HOME_SLOT, OFFHAND_BUTTON, SlotActionType.SWAP);
            return;
        }

        // Надеть: ищем талисман (сначала в HOME_SLOT)
        int found = -1;
        if (isTalisman(at(p, HOME_SLOT))) found = HOME_SLOT;
        else for (int i = 44; i >= 9; i--) if (isTalisman(at(p, i))) { found = i; break; }
        if (found == -1) return;
        click(mc, found, OFFHAND_BUTTON, SlotActionType.SWAP);
    }
}
