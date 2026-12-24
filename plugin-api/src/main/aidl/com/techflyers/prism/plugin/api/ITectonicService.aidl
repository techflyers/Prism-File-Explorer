package com.techflyers.prism.plugin.api;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import com.techflyers.prism.plugin.api.ITectonicCallback;

/**
 * Isolated LaTeX-to-PDF compiler plugin contract.
 * All file inputs and outputs travel strictly as ParcelFileDescriptors (no raw host paths).
 */
interface ITectonicService {
    int getProtocolVersion();
    String getEngineVersion();
    String getPluginId();
    int getPid();
    boolean isBinaryAvailable();

    /**
     * Compiles [inputTex] into [outputPdf].
     *
     * @param siblingFiles Optional Bundle mapping sanitized relative filenames to read-only ParcelFileDescriptors.
     * @param untrusted When true, plugin MUST pass `--untrusted` and disallow escape features.
     * @param bundleUrl Optional HTTPS bundle URL or localhost relay URL.
     * @return Bundle with keys: ok (boolean), exitCode (int), error (String), log (String), binaryMissing (boolean).
     */
    Bundle compile(
        in ParcelFileDescriptor inputTex,
        String jobName,
        in Bundle siblingFiles,
        boolean untrusted,
        String bundleUrl,
        in ParcelFileDescriptor outputPdf,
        ITectonicCallback callback
    );

    Bundle compileWithRequestId(
        long requestId,
        in ParcelFileDescriptor inputTex,
        String jobName,
        in Bundle siblingFiles,
        boolean untrusted,
        String bundleUrl,
        in ParcelFileDescriptor outputPdf,
        ITectonicCallback callback
    );

    oneway void cancelCompile(long requestId);
}
