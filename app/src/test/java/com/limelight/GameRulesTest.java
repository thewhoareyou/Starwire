package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;

import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;

/**
 * The stream screen's decisions that don't need a device: which orientation it asks for,
 * what a multi-finger tap does, and when the drawn cursors serve the pointer.
 */
public class GameRulesTest {
    private static final int LANDSCAPE = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;
    private static final int PORTRAIT = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT;
    private static final int ANY = ActivityInfo.SCREEN_ORIENTATION_FULL_USER;

    // 1080p, one of the resolution options, so not "native"
    private static final int W = 1920;
    private static final int H = 1080;

    private static int orientation(int screenWidth, int screenHeight, boolean hinge, boolean osc,
                                   int streamWidth, int streamHeight) {
        return Game.streamOrientation(PreferenceConfiguration.isSquarishScreen(screenWidth, screenHeight),
                hinge, osc, streamWidth, streamHeight);
    }

    @Test
    public void phonesAndTabletsAlwaysAskForLandscape() {
        assertEquals("16:9 tablet", LANDSCAPE, orientation(2560, 1600, false, false, W, H));
        assertEquals("phone", LANDSCAPE, orientation(1080, 2400, false, false, W, H));
        // Even a native portrait resolution on a regular screen stays landscape, as before
        assertEquals("phone, native portrait", LANDSCAPE, orientation(1080, 2400, false, false, 1080, 2400));
    }

    @Test
    public void aFoldsCoverScreenKeepsLandscape() {
        // About a Galaxy Z Fold 6's cover screen: the device has a hinge, the screen is a tall phone's
        assertEquals(LANDSCAPE, orientation(968, 2376, true, false, W, H));
        assertEquals("with the on-screen controller", LANDSCAPE, orientation(968, 2376, true, true, W, H));
    }

    @Test
    public void aFoldsInnerScreenFollowsTheDevice() {
        // 76b84b24: forcing landscape here could hand the stream a rotated, shrunk surface
        assertTrue(PreferenceConfiguration.isSquarishScreen(1856, 2160));
        assertEquals(ANY, orientation(1856, 2160, true, false, W, H));
        // Whatever the other settings would have asked for
        assertEquals("with the on-screen controller", ANY, orientation(1856, 2160, true, true, W, H));
        assertEquals("native portrait", ANY, orientation(1856, 2160, true, false, 1856, 2160));
        assertEquals("native landscape", ANY, orientation(1856, 2160, true, false, 2160, 1856));
    }

    @Test
    public void squarishScreensWithoutAHingeKeepTheOldRules() {
        // A 5:4 screen, with no hinge sensor
        assertEquals("no reason to lock", ANY, orientation(1280, 1024, false, false, W, H));
        assertEquals("on-screen controller", LANDSCAPE, orientation(1280, 1024, false, true, W, H));
        assertEquals("native portrait", PORTRAIT, orientation(1280, 1024, false, false, 1024, 1280));
        assertEquals("native landscape", LANDSCAPE, orientation(1280, 1024, false, false, 1280, 1024));
        // A native resolution decides over the on-screen controller
        assertEquals("native portrait with the controller", PORTRAIT,
                orientation(1280, 1024, false, true, 1024, 1280));
    }

    @Test
    public void threeFingersToggleTheKeyboardAndFourOpenTheMenu() {
        // Issue #6: the upstream Moonlight mapping — a three-finger tap brings up the
        // soft keyboard, four or more open the overlay menu (the floating button and
        // holding Select on a controller reach it too)
        assertEquals(Game.TAP_KEYBOARD, Game.multiFingerTapAction(3, 100));
        assertEquals(Game.TAP_MENU, Game.multiFingerTapAction(4, 100));
        assertEquals("more fingers still mean the menu", Game.TAP_MENU,
                Game.multiFingerTapAction(5, 100));
    }

    @Test
    public void slowGesturesAreNotTaps() {
        // Held past the threshold a gesture is just a touch, whatever the finger count
        assertEquals(Game.TAP_NONE,
                Game.multiFingerTapAction(3, Game.MULTI_FINGER_TAP_THRESHOLD));
        assertEquals(Game.TAP_NONE,
                Game.multiFingerTapAction(4, Game.MULTI_FINGER_TAP_THRESHOLD + 500));
    }

    @Test
    public void oneAndTwoFingerTouchesAreNotTaps() {
        // Single and paired fingers keep their normal touch meaning
        assertEquals(Game.TAP_NONE, Game.multiFingerTapAction(1, 50));
        assertEquals(Game.TAP_NONE, Game.multiFingerTapAction(2, 50));
    }

    @Test
    public void theMenuDrawsItsOwnCursorOnlyWhileCaptureIsHeld() {
        // The overlay menu drives a software cursor from the captured deltas rather than
        // releasing pointer capture: re-acquiring it afterwards loses the mouse's motion
        // events on Samsung's Android 10 input stack. The system cursor serves the menu
        // whenever nothing is captured.
        assertTrue(Game.menuShouldUseSoftwareCursor(true, false, true));
        assertFalse("ungrabbed input", Game.menuShouldUseSoftwareCursor(false, false, true));
        assertFalse("cursor already free", Game.menuShouldUseSoftwareCursor(true, true, true));
        assertFalse("no capture held", Game.menuShouldUseSoftwareCursor(true, false, false));
        assertFalse("ungrabbed and free", Game.menuShouldUseSoftwareCursor(false, true, false));
    }

    @Test
    public void mouseDeltasMoveThePositionInProportionToTheReference() {
        // A delta of half the reference width moves the cursor half way across the stream,
        // whatever the units; smaller references make the same delta count for more
        assertEquals(0.75f, Game.mousePositionAfterDelta(0.5f, 250, 1000), 0.0001f);
        assertEquals(0.6f, Game.mousePositionAfterDelta(0.5f, 100, 1000), 0.0001f);
        assertEquals(0.7f, Game.mousePositionAfterDelta(0.5f, 100, 500), 0.0001f);
        assertEquals(0.4f, Game.mousePositionAfterDelta(0.5f, -100, 1000), 0.0001f);
    }

    @Test
    public void mousePositionsClampAtTheStreamEdges() {
        // Deltas past an edge are spent, not saved up: the cursor waits at the edge, and the
        // next delta back starts from it. Since the host is sent the same clamped position,
        // the drawn cursor and the host's stay together at the edges too.
        assertEquals(1f, Game.mousePositionAfterDelta(0.9f, 500, 1000), 0.0001f);
        assertEquals(0f, Game.mousePositionAfterDelta(0.1f, -500, 1000), 0.0001f);
        assertEquals(0.9f, Game.mousePositionAfterDelta(1f, -100, 1000), 0.0001f);
    }

    @Test
    public void aMissingReferenceLeavesThePositionAlone() {
        // Before layout the stream view has no size; a delta then must not divide by it
        assertEquals(0.5f, Game.mousePositionAfterDelta(0.5f, 100, 0), 0.0001f);
        assertEquals(0.5f, Game.mousePositionAfterDelta(0.5f, 100, 1), 0.0001f);
    }

    @Test
    public void theCursorScalesWithTheZoomedStream() {
        // Unzoomed, a position half way across the view lands half way across it
        assertEquals(500f, Game.cursorPositionInContainer(0, 0.5f, 1000, 1f), 0.0001f);
        // Zoomed in 2x, the same position on the stream moves twice as far across the
        // container, as the video it is in does
        assertEquals(1000f, Game.cursorPositionInContainer(0, 0.5f, 1000, 2f), 0.0001f);
        // A panned view shifts the position with it, even off the container's edge
        assertEquals(300f, Game.cursorPositionInContainer(-200, 0.5f, 1000, 1f), 0.0001f);
        assertEquals(120f, Game.cursorPositionInContainer(120, 0f, 1000, 2f), 0.0001f);
    }

    @Test
    public void theStreamCursorShowsOnlyForACapturedHiddenPointer() {
        // The drawn stream cursor exists so a mouse stays visible when the host cursor
        // isn't in the video. It hands off to the system cursor when that is freed, and
        // to the menu cursor while the sheet is up.
        assertTrue(Game.clientCursorShouldShow(true, true, false, true, false));
        assertFalse("setting off", Game.clientCursorShouldShow(false, true, false, true, false));
        assertFalse("ungrabbed input", Game.clientCursorShouldShow(true, false, false, true, false));
        assertFalse("system cursor free", Game.clientCursorShouldShow(true, true, true, true, false));
        assertFalse("no capture held", Game.clientCursorShouldShow(true, true, false, false, false));
        assertFalse("menu cursor active", Game.clientCursorShouldShow(true, true, false, true, true));
    }
}
