package com.nanatsu.nntz;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

import java.util.Map;

/**
 * Clan locks for the swords.
 * <ul>
 *   <li>Dark swords (demon clan) can only be used by demon clan and hybrid forms.</li>
 *   <li>Holy swords (goddess clan, Rhitta...) can only be used by goddess clan and hybrid forms.</li>
 *   <li>Hybrid forms (hibrido*) can use both.</li>
 *   <li>Sword abilities other than the projectile and the Full Counter need a form of GREATER rank or above
 *       (archangel / commandment tier, see {@link NntzRank#defaultFor(NntzFormDefs.Form)}; editable in the config).</li>
 * </ul>
 * Creative-mode players ignore every lock. Edit {@link #SWORD_CLAN} to move a sword to the other clan.
 */
@EventBusSubscriber(modid = NntzMod.MODID)
public final class NntzClan {
    private NntzClan() {}

    public enum Clan { DEMON, HOLY, HYBRID }

    /** Which clan each sword belongs to (HYBRID is never a sword clan). */
    public static final Map<String, Clan> SWORD_CLAN = Map.ofEntries(
            // demon clan
            Map.entry("espada_rei", Clan.DEMON),
            Map.entry("hellblaze", Clan.DEMON),
            Map.entry("curta_mana", Clan.DEMON),
            Map.entry("lostvayne", Clan.DEMON),
            Map.entry("lostvayne_assault", Clan.DEMON),
            Map.entry("rebellion", Clan.DEMON),
            // goddess clan
            Map.entry("rhitta", Clan.HOLY),
            Map.entry("alada", Clan.HOLY),
            Map.entry("lamina_divina", Clan.HOLY),
            Map.entry("gideon", Clan.HOLY),
            Map.entry("harritt", Clan.HOLY),
            Map.entry("courechouse", Clan.HOLY),
            Map.entry("raio", Clan.HOLY),
            Map.entry("excalibur", Clan.HOLY));

    /** Clan of a transformation, or null when it has none (fairies, giants, vampires...). */
    public static Clan clanOf(NntzFormDefs.Form form) {
        if (form == null) return null;
        if (form.id().startsWith("hibrido")) return Clan.HYBRID;
        java.util.List<String> fam = java.util.List.of(form.families());
        if (fam.contains("demonio")) return Clan.DEMON;
        if (fam.contains("arcanjo")) return Clan.HOLY;
        return null;
    }

    private static boolean bypass(Player player) {
        return player.isCreative() || player.isSpectator();
    }

    /** True when {@code player} may use (swing / right-click) the sword called {@code swordName}. */
    public static boolean canWield(Player player, String swordName) {
        if (bypass(player)) return true;
        Clan sword = SWORD_CLAN.get(swordName);
        if (sword == null) return true;
        Clan clan = clanOf(NntzForms.current(player));
        return clan == Clan.HYBRID || clan == sword;
    }

    /** True when the player's form is GREATER rank or above (archangel / commandment). */
    public static boolean canUseAbilities(Player player) {
        if (bypass(player)) return true;
        NntzFormDefs.Form form = NntzForms.current(player);
        return form != null && NntzConfig.formRank(form).atLeast(NntzRank.GREATER);
    }

    public static void tell(Player player, String key) {
        if (player instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable(key), true);
    }

    /** Wrong clan: the sword cannot even hit. */
    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        Player player = event.getEntity();
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof NntzSwordItem sword)) return;
        if (canWield(player, sword.swordName())) return;
        event.setCanceled(true);
        tell(player, SWORD_CLAN.get(sword.swordName()) == Clan.DEMON ? "message.nntz.sword_demon_only" : "message.nntz.sword_holy_only");
    }
}
