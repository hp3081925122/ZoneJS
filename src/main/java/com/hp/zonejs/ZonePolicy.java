package com.hp.zonejs;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;

public abstract class ZonePolicy<T extends ZonePolicy<T>> {
    static final Set<String> KEYS = Set.of("pvp", "damage", "blockBreak", "blockPlace", "blockInteract", "entityInteract", "explosion", "mobSpawn", "itemUse", "itemPickup", "enter", "exit", "teleport");
    final CompoundTag policy = new CompoundTag();

    abstract T self();
    void beforePolicyChange() {}
    void policyChanged() {}

    private T put(String key, Boolean value) {
        beforePolicyChange();
        if (value == null) {
            if (!policy.contains(key)) return self();
            policy.remove(key);
        } else {
            if (policy.contains(key) && policy.getBooleanOr(key, false) == value) return self();
            policy.putBoolean(key, value);
        }
        policyChanged();
        return self();
    }

    static String checked(String key) {
        if (!KEYS.contains(key)) throw new IllegalArgumentException("Unknown ZoneJS rule: " + key);
        return key;
    }

    public T rule(String key, boolean allow) { return put(checked(key), allow); }
    public T clearRule(String key) { return put(checked(key), null); }
    public Boolean getRule(String key) { return local(checked(key)); }

    Boolean local(String key) { return policy.contains(key) ? policy.getBooleanOr(key, false) : null; }

    public T allowPVP(boolean value) { return rule("pvp", value); }
    public T allowDamage(boolean value) { return rule("damage", value); }
    public T allowBlockBreak(boolean value) { return rule("blockBreak", value); }
    public T allowBlockPlace(boolean value) { return rule("blockPlace", value); }
    public T allowBlockInteract(boolean value) { return rule("blockInteract", value); }
    public T allowEntityInteract(boolean value) { return rule("entityInteract", value); }
    public T allowExplosion(boolean value) { return rule("explosion", value); }
    public T allowMobSpawn(boolean value) { return rule("mobSpawn", value); }
    public T allowItemUse(boolean value) { return rule("itemUse", value); }
    public T allowItemPickup(boolean value) { return rule("itemPickup", value); }
    public T allowEnter(boolean value) { return rule("enter", value); }
    public T allowExit(boolean value) { return rule("exit", value); }
    public T allowTeleport(boolean value) { return rule("teleport", value); }

    public T itemRule(String id, boolean allow) { return put("item:" + Identifier.parse(id), allow); }
    public T clearItemRule(String id) { return put("item:" + Identifier.parse(id), null); }

    public T trust(String uuid) { return put("trust:" + UUID.fromString(uuid), true); }
    public T untrust(String uuid) { return put("trust:" + UUID.fromString(uuid), null); }
    public T bypassTag(String tag) { return put("tag:" + validTag(tag), true); }
    public T removeBypassTag(String tag) { return put("tag:" + validTag(tag), null); }

    private static String validTag(String tag) {
        if (tag == null || tag.isBlank()) throw new IllegalArgumentException("Empty bypass tag");
        return tag;
    }

    boolean exempt(ServerPlayer player) {
        if (player == null) return false;
        if (player.entityTags().contains("zonejs_bypass")) return true;
        if (policy.getBooleanOr("trust:" + player.getStringUUID(), false)) return true;
        for (String tag : player.entityTags()) if (policy.getBooleanOr("tag:" + tag, false)) return true;
        return false;
    }
}
