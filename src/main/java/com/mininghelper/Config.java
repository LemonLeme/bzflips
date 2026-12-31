package com.mininghelper;

/** Saved to config/mininghelper.json. Edit it, then restart the game. */
public final class Config {
    public boolean corpseEsp = true;       // set false on servers that ban ESP, such as official Hypixel
    public boolean cameraDebounce = true;  // ignore an accidental double press of the view key
    public boolean mineshaftTitle = true;  // big title with the shaft type and corpses
    public boolean abilityTimer = true;    // pickaxe ability cooldown and ready title
    public boolean pickobulusPreview = true; // outline and pity estimate (needs abilityTimer)
    public double pickobulusRadius = 3.5;    // change if the preview count is consistently off
}
