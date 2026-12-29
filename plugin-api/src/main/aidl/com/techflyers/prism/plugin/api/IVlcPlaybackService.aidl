package com.techflyers.prism.plugin.api;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Surface;
import com.techflyers.prism.plugin.api.IVlcPlaybackCallback;

interface IVlcPlaybackService {
    int getProtocolVersion();
    String getEngineVersion();
    String getPluginId();
    int getPid();

    boolean startSession(boolean audioOnly, IVlcPlaybackCallback callback);
    void loadMedia(in ParcelFileDescriptor mediaFd, String extHint, long startPositionMs, in Bundle subtitleBundle);
    void addSubtitle(in ParcelFileDescriptor subFd, String nameHint, boolean select);

    // Single raw Surface from host TextureView (API 26+, SW decode blends subtitles directly).
    void attachSurface(in Surface surface, int width, int height);
    void setWindowSize(int width, int height);
    void detachSurface();

    // Non-blocking / oneway controls (never routed through 25s callGuarded kill timeout).
    oneway void play();
    oneway void pause();
    oneway void stop();
    oneway void seekTo(long positionMs);
    oneway void setRate(float rate);
    oneway void setVolume(int volumePercent);
    oneway void setAudioTrack(int trackId);
    oneway void setSpuTrack(int trackId);
    oneway void setSpuDelay(long delayUs);
    oneway void setEqualizerBands(in float[] bandLevelsDb);

    // Replaces VlcMediaSourceHelper.parseDurationAndMetadata for host audio scanning.
    Bundle parseMetadata(in ParcelFileDescriptor mediaFd, String extHint);

    void releaseSession();
}
