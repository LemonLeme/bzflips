package com.bzflips;

/** Saved to config/bzflips.json. Edit it, then restart the game. */
public final class Config {
    public double taxPercent = 1.25;          // lower it if you have the Bazaar Flipper upgrade
    public double maxBuyPrice = 5_000_000;    // most you want to pay per item
    public double minWeeklyVolume = 50_000;   // skips items that barely trade
    public double maxMarginPercent = 50;      // huge margins are usually manipulation
    public int rows = 8;
    public double budget = 10_000_000;        // coins you can tie up in one flip
    public double marketSharePercent = 10;    // share of hourly trades you expect to get
    public boolean corpseEsp = true;           // set false on servers that ban ESP, such as official Hypixel
}
