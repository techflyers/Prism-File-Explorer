package com.techflyers.prism.plugin.api;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

/**
 * Sandboxed ImageMagick decoder/editor/converter plugin contract.
 * Zero raw filesystem paths cross the Binder boundary.
 */
interface IMagickService {
    int getProtocolVersion();
    String getEngineVersion();
    String getPluginId();
    int getPid();
    boolean isNativeEngineReady();

    Bundle ping(in ParcelFileDescriptor input, String fileExtHint);

    Bundle decode(
        in ParcelFileDescriptor input,
        String fileExtHint,
        int maxDimension,
        int frameIndex,
        boolean allowBlobFallback,
        in ParcelFileDescriptor outRgba
    );

    Bundle convert(
        in ParcelFileDescriptor input,
        String fileExtHint,
        in ParcelFileDescriptor output,
        String targetFormat,
        int quality,
        int maxDimension,
        boolean stripMetadata
    );

    Bundle applyEditOp(
        in ParcelFileDescriptor input,
        String fileExtHint,
        in ParcelFileDescriptor output,
        String targetFormat,
        int opCode,
        in int[] intArgs,
        in float[] floatArgs,
        int quality
    );

    Bundle encodeFromRgba(
        in ParcelFileDescriptor inRgba,
        int width,
        int height,
        in ParcelFileDescriptor output,
        String targetFormat,
        int quality,
        boolean stripMetadata
    );

    Bundle drawStrokes(
        in ParcelFileDescriptor input,
        String fileExtHint,
        in ParcelFileDescriptor output,
        String targetFormat,
        in int[] pathCounts,
        in float[] pointsXY,
        in int[] colorsArgb,
        in float[] strokeWidths,
        int quality
    );
}
