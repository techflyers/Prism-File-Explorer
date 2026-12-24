package com.techflyers.prism.plugin.api;

/**
 * Base metadata and health-check interface implemented by every Prism+ companion plugin service.
 * Concrete plugin services (Tectonic, ImageMagick, LibreOffice) expose ParcelFileDescriptor-only
 * data planes alongside or extending this contract.
 */
interface IPrismPluginService {
    int getProtocolVersion();
    String getEngineVersion();
    String getPluginId();
    int getPid();
}
