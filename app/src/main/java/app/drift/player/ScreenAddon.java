package app.drift.player;

/** Lifecycle for optional controls supplied by an edition. */
interface ScreenAddon {
    ScreenAddon NONE=new ScreenAddon(){};
    default void show(){}
    default void hide(){}
    default void controlsVisible(boolean visible){}
    default boolean handlePermission(int request){return false;}
}
