package app.drift.player;

/** Shared releases. Each edition includes its own history, newest first. */
record ReleaseNote(String version,String title,String description) {
    static final ReleaseNote V2_26=new ReleaseNote("2.26","Turn upright to exit full screen",
            "After watching in landscape, turn your phone upright to leave full screen automatically. Your video keeps playing from the same spot.");
    static final ReleaseNote V2_25=new ReleaseNote("2.25","Smoother playback",
            "Drift adapts to slow connections and retries interrupted streams. Full screen now fills the display. Tap Fit video to see the edges. See where you resumed, skip labeled intros and credits and choose Play now or Cancel before the next episode. Drift confirms when it sends a watched result to Stremio. Settings includes battery saver and control feedback.");
    static final ReleaseNote V2_24=new ReleaseNote("2.24","Watched at 90%",
            "Drift reports an episode as watched when it ends or you leave at 90% or later. Reaching 90% never interrupts playback.");
    static final ReleaseNote V2_23=new ReleaseNote("2.23","Next episode and watched progress",
            "Fixed Next episode after reopening the player and improved how Drift returns progress to Stremio.");
    static final ReleaseNote V2_22=new ReleaseNote("2.22","Screen-off autoplay",
            "Play the next matching download while locked. Turn on Season pack autoplay in Settings to try the same Torrentio pack without another sign-in. The status bar stays visible for calls.");
    static final ReleaseNote V2_21=new ReleaseNote("2.21","Simpler playback",
            "Removed the TorBox connection and its saved sign-in. Choose your stream in Stremio as usual. Next episode still opens Stremio or plays a matching download.");
    static final ReleaseNote V2_20=new ReleaseNote("2.20","Library playback",
            "This version added optional account-based autoplay. Version 2.21 removed it.");
    static final ReleaseNote V2_19=new ReleaseNote("2.19","Next episode",
            "Open the next episode in Stremio or play the next matching download. Turn it off in Playback. We removed the clear history button and kept Resume.");
    static final ReleaseNote V2_18=new ReleaseNote("2.18","Offline release notes",
            "Read what changed in this edition from Settings, even without an internet connection.");
    static final ReleaseNote V2_15=new ReleaseNote("2.15","A new blue theme",
            "Navy backgrounds and sky-blue controls match the blue wave icon.");
    static final ReleaseNote V2_12=new ReleaseNote("2.12","Smoother streaming",
            "Videos start sooner on fast connections. After a stall, the player buffers a little more to reduce repeated pauses.");
    static final ReleaseNote V2_11=new ReleaseNote("2.11","Watched episodes in Stremio",
            "When you start an episode from Stremio, the player reports completion at the end or if you exit after 90%.");
}
