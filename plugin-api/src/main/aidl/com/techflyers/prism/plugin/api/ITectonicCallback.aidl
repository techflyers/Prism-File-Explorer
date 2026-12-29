package com.techflyers.prism.plugin.api;

oneway interface ITectonicCallback {
    void onLogLine(String line);
    void onStatus(String message);
}
