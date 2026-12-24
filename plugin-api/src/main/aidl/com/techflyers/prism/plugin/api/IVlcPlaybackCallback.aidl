package com.techflyers.prism.plugin.api;

import android.os.Bundle;

oneway interface IVlcPlaybackCallback {
    void onStateChanged(int state, long positionMs, long durationMs);
    void onPositionChanged(long positionMs, long durationMs, boolean isPlaying);
    void onVideoSizeChanged(int width, int height);
    void onTracksChanged(in Bundle tracksBundle);
    void onError(String message);
    void onEnded();
}
