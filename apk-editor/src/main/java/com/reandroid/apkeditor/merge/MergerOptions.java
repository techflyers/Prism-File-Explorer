/*
 *  Copyright (C) 2022 github.com/REAndroid
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.reandroid.apkeditor.merge;

import com.reandroid.apkeditor.Options;

public class MergerOptions extends Options {

    public String extractNativeLibs;
    public boolean validateResDir;
    public boolean cleanMeta;
    public boolean validateModules;
    public String resDirName;

    public MergerOptions() {
        super();
    }

    public String getExtractNativeLibs() {
        String value = this.extractNativeLibs;
        return value == null ? "manifest" : value;
    }
}
