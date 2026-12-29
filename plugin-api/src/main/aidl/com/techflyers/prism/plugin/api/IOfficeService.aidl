package com.techflyers.prism.plugin.api;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

/**
 * Isolated LibreOffice-Lite document conversion plugin contract.
 * All document I/O uses ParcelFileDescriptors (no raw filesystem paths).
 */
interface IOfficeService {
    int getProtocolVersion();
    String getEngineVersion();
    String getPluginId();
    int getPid();
    boolean isNativeEngineReady();

    /**
     * Converts [input] (hinted by [fileExt]) into [format] ("pdf" or "xlsx") written to [output].
     * @return Bundle with keys: ok (boolean), error (String), needsPassword (boolean), binaryMissing (boolean).
     */
    Bundle convert(
        in ParcelFileDescriptor input,
        String fileExt,
        String format,
        String password,
        in ParcelFileDescriptor output
    );
}
