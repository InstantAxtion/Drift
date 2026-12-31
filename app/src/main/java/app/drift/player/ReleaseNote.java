package app.drift.player;

/** Shared releases. Each edition includes its own history, newest first. */
record ReleaseNote(String version,String title,String description) {
    static final ReleaseNote V2_20=new ReleaseNote("2.20","TorBox autoplay",
            "Connect TorBox in Settings to play matching episodes from your library in a row, even with the screen off. Look for TorBox in the Next episode button.");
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
