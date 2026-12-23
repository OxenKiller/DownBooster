// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster;

/** The only things Open Booster ever asks Shizuku to do. */
interface IHelper {
    void destroy() = 16777114; // Fixed by Shizuku.
    /** Lets this app see the audio session of every app. */
    boolean seeApps(String self) = 1;
    /** The app's audio focus setting, as a mode for setFocus. */
    String focus(String app) = 2;
    boolean setFocus(String app, String mode) = 3;
}
