// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.services;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

/** A minimal in-memory economy with one currency and no banks, so Vault has a provider. */
@SuppressWarnings(
        "deprecation") // the name-based Vault methods are deprecated but still part of the
// interface
final class FixtureEconomy implements Economy {

    private static final double START = 100.0;
    private final Map<UUID, Double> balances = new ConcurrentHashMap<>();

    private static UUID id(OfflinePlayer player) {
        return player.getUniqueId();
    }

    @SuppressWarnings("deprecation")
    private static OfflinePlayer player(String name) {
        return Bukkit.getOfflinePlayer(name);
    }

    private EconomyResponse ok(double amount, UUID id) {
        return new EconomyResponse(amount, balances.get(id), ResponseType.SUCCESS, "");
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public String getName() {
        return "ErisCoin";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 2;
    }

    @Override
    public String format(double amount) {
        return String.format(java.util.Locale.ROOT, "%.2f EC", amount);
    }

    @Override
    public String currencyNamePlural() {
        return "ErisCoins";
    }

    @Override
    public String currencyNameSingular() {
        return "ErisCoin";
    }

    @Override
    public boolean hasAccount(String name) {
        return hasAccount(player(name));
    }

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return balances.containsKey(id(player));
    }

    @Override
    public boolean hasAccount(String name, String world) {
        return hasAccount(name);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String world) {
        return hasAccount(player);
    }

    @Override
    public double getBalance(String name) {
        return getBalance(player(name));
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        return balances.getOrDefault(id(player), 0.0);
    }

    @Override
    public double getBalance(String name, String world) {
        return getBalance(name);
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return getBalance(player);
    }

    @Override
    public boolean has(String name, double amount) {
        return getBalance(name) >= amount;
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return getBalance(player) >= amount;
    }

    @Override
    public boolean has(String name, String world, double amount) {
        return has(name, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, String world, double amount) {
        return has(player, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(String name, double amount) {
        return withdrawPlayer(player(name), amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        UUID id = id(player);
        if (!balances.containsKey(id) || balances.get(id) < amount) {
            return new EconomyResponse(
                    0, balances.getOrDefault(id, 0.0), ResponseType.FAILURE, "insufficient funds");
        }
        balances.merge(id, -amount, Double::sum);
        return ok(amount, id);
    }

    @Override
    public EconomyResponse withdrawPlayer(String name, String world, double amount) {
        return withdrawPlayer(name, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String world, double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(String name, double amount) {
        return depositPlayer(player(name), amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        UUID id = id(player);
        if (!balances.containsKey(id)) {
            return new EconomyResponse(0, 0, ResponseType.FAILURE, "no account");
        }
        balances.merge(id, amount, Double::sum);
        return ok(amount, id);
    }

    @Override
    public EconomyResponse depositPlayer(String name, String world, double amount) {
        return depositPlayer(name, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String world, double amount) {
        return depositPlayer(player, amount);
    }

    private static EconomyResponse noBanks() {
        return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "no banks");
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, String player) {
        return noBanks();
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return noBanks();
    }

    @Override
    public List<String> getBanks() {
        return List.of();
    }

    @Override
    public boolean createPlayerAccount(String name) {
        return createPlayerAccount(player(name));
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        return balances.putIfAbsent(id(player), START) == null;
    }

    @Override
    public boolean createPlayerAccount(String name, String world) {
        return createPlayerAccount(name);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String world) {
        return createPlayerAccount(player);
    }
}
