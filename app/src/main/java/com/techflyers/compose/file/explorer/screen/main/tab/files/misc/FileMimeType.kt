package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

object FileMimeType {
    const val apkFileType = "apk"
    const val isoFileType = "iso"
    const val pdfFileType = "pdf"
    const val sqlFileType = "sql"
    const val svgFileType = "svg"
    const val javaFileType = "java"
    const val kotlinFileType = "kt"
    const val jsonFileType = "json"
    const val markdownFileType = "md"
    const val xmlFileType = "xml"
    const val prismPrefsFileType = "prismprefs"
    const val anyFileType = "*/*"

    @JvmField
    val latexFileType = setOf("tex", "latex")
    val latexMimeTypes = setOf("application/x-tex", "text/x-tex", "application/x-latex")

    @JvmField
    val officeFileType = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")

    @JvmField
    val officeThumbnailFileType = setOf(
        "doc", "docx", "docm", "dot", "dotx", "dotm",
        "xls", "xlsx", "xlsm", "xlt", "xltx", "xltm",
        "ppt", "pptx", "pptm", "pps", "ppsx", "pot", "potx", "potm",
        "odt", "ott", "ods", "ots", "odp", "otp",
        "rtf", "rtx"
    )

    @JvmField
    val htmlFileType = setOf("html", "htm")

    @JvmField
    val docFileType = setOf("doc", "docx")

    @JvmField
    val excelFileType = setOf("xls", "xlsx", "xlsm", "xlt", "xltx", "csv", "tsv", "ods")

    @JvmField
    val pptFileType = setOf("ppt", "pptx")

    const val epubFileType = "epub"

    const val djvuFileType = "djvu"

    @JvmField
    val djvuFileTypes = setOf("djvu", "djv")

    @JvmField
    val mobiFileType = setOf("mobi", "azw", "azw3", "prc")

    @JvmField
    val rtfFileType = setOf("rtf", "rtx")

    const val odtFileType = "odt"

    @JvmField
    val fb2FileType = setOf("fb2")

    @JvmField
    val ebookFileType = setOf(
        epubFileType,
        "mobi", "azw", "azw3", "prc",
        "rtf", "rtx",
        "odt",
        "fb2"
    )

    @JvmField
    val comicFileType = setOf("cbz", "cbr", "cb7", "cbt")

    @JvmField
    val fontFileType = setOf("ttf", "otf")

    @JvmField
    val documentFileType = setOf(
        pdfFileType,
        "doc", "docx", "dot", "dotx", "docm", "dotm",
        "xls", "xlsx", "xlsm", "xlt", "xltx", "csv", "tsv",
        "ppt", "pptx", "pptm", "pot", "potx", "pps", "ppsx",
        "odt", "ods", "odp", "odg", "odf",
        "txt", "text", "rtf", "rtx", markdownFileType, "markdown",
        "tex", "latex",
        epubFileType, "mobi", "azw", "azw3", "fb2", "djvu",
        "cbz", "cbr", "cb7", "cbt",
        "pages", "numbers", "key", "log", "wps"
    )

    @JvmField
    val vectorFileType = setOf(
        "svg", "ai", "eps", "epsf", "epsi", "ept", "pdf", "dxf",
        "wmf", "emf", "cdr", "odg", "swf"
    )

    @JvmField
    val model3dFileType = setOf(
        "glb", "gltf", "obj", "stl", "ply", "3mf", "off"
    )

    /**
     * All archive-like extensions — used for icon recognition and hasKnownExtension().
     * Covers lib7za pack+unpack formats, unpack-only formats, and common aliases.
     */
    @JvmField
    val archiveFileType = setOf(
        // lib7za Pack + Unpack
        "7z", "xz", "bz2", "bzip2", "gz", "gzip", "tar", "zip", "wim",
        // lib7za Unpack Only
        "apfs", "ar", "arj", "cab", "chm", "cpio", "cramfs", "dmg",
        "ext", "fat", "gpt", "hfs", "ihex", "iso", "lzh", "lzma",
        "mbr", "msi", "nsis", "ntfs", "qcow2", "rar", "rpm", "squashfs",
        "udf", "uefi", "vdi", "vhd", "vhdx", "vmdk", "xar", "z",
        // ZSTD / LZ4
        "zst", "zstd", "tzst", "lz4",
        // Common aliases / wrappers
        "jar", "war", "ear", "tgz", "tbz2", "tbz", "txz", "lz", "obb",
        // Comic book archives & e-books
        "cbz", "cbr", "cb7", "cbt", epubFileType
    )

    /**
     * Archive extensions that the app can browse (open in the archive viewer).
     * All are routed through lib7za native binary.
     */
    @JvmField
    val supportedArchiveFileType = setOf(
        // lib7za Pack + Unpack
        "7z", "xz", "bz2", "bzip2", "gz", "gzip", "tar", "zip", "wim",
        // lib7za Unpack Only
        "apfs", "ar", "arj", "cab", "chm", "cpio", "cramfs", "dmg",
        "ext", "fat", "gpt", "hfs", "ihex", "iso", "lzh", "lzma",
        "mbr", "msi", "nsis", "ntfs", "qcow2", "rar", "rpm", "squashfs",
        "udf", "uefi", "vdi", "vhd", "vhdx", "vmdk", "xar", "z",
        // ZSTD / LZ4
        "zst", "zstd", "tzst", "lz4",
        // Common aliases / wrappers
        "jar", "war", "ear", "tgz", "tbz2", "tbz", "txz", "lz",
        // Comic book archives & e-books
        "cbz", "cbr", "cb7", "cbt", epubFileType,
        // APK/APKS handled separately via ApkDialog but also zip-browsable
        "apk", "apks"
    )

    /**
     * Formats that lib7za can CREATE (pack), shown in the compression dialog.
     * The string is the output file extension.
     */
    @JvmField
    val nativeCompressFormats = setOf("7z", "zip", "tar", "gz", "bz2", "xz", "wim", "tgz", "tbz2", "txz")

    @JvmField
    val videoFileType = setOf(
        "mp4", "mov", "qt", "avi", "mkv", "wmv", "m4v", "3gp", "3g2", "3gpp",
        "webm", "flv", "f4v", "mpeg", "mpg", "m2v", "m2ts", "mts", "ts",
        "ogv", "mxf", "vob", "asf", "divx", "rm", "rmvb", "mp2v", "mpv"
    )

    @JvmField
    val codeFileType = setOf(
        javaFileType, "xml", "nzb", "opml", "xsd", "xsl", "py", "css", kotlinFileType, "cs", "xml", jsonFileType,
        "js", "ts", "php", "rb", "pl", "sh", "cpp", "c", "h", "swift", "go", "rs",
        "scala", "sql", "r", "ini", "yaml", "yml",
        "f", "for", "f77", "f90", "f95", "f03", "f08"
    )

    @JvmField
    val editableFileType = setOf(
        "txt", "text", "log", "dsc", "apt", "rtf", "rtx",
        "csv", "tsv", "ini", "conf", "cfg", "nfo", "json", "xml"
    )

    @JvmField
    val imageFileType = setOf(
        "png", "jpeg", "jpg", "jpe", "jfif",
        "heic", "heif", "avif", "jxl",
        "tiff", "tif", "gif", "webp", svgFileType, "bmp", "dib",
        "ico", "cur", "psd", "psb", "xcf", "tga", "pcx", "dds", "hdr",
        "jp2", "j2k", "jpc", "jpt", "qoi",
        "pbm", "pgm", "ppm", "pam", "pfm", "pnm",
        "sgi", "rgb", "rgba", "wbmp", "xbm", "xpm",
        "fits", "fts", "dpx", "cin", "pcd", "pict", "pct",
        "sun", "ras", "wpg", "xwd", "mng", "jng",
        "viff", "vicar", "tim", "tm2", "fax", "raw"
    )

    /** Image extensions decoded natively by Android BitmapFactory/ImageDecoder or bundled Coil decoders. */
    @JvmField
    val builtInThumbnailImageExtensions = setOf(
        "png", "jpeg", "jpg", "jpe", "jfif",
        "heic", "heif", "avif", "jxl",
        "gif", "webp", svgFileType, "bmp", "wbmp",
        "jp2", "j2k", "jpc", "jpx"
    )

    /**
     * Specialty raster formats with distinct binary headers that can be thumbnailed via
     * on-demand ImageMagick when installed and enabled. Excludes headerless/ambiguous formats
     * (e.g. raw, rgb, rgba, cin, tim, fax, wpg) that are unsafe for automatic list previews.
     */
    @JvmField
    val magickThumbnailImageExtensions = setOf(
        "tiff", "tif", "psd", "psb", "xcf", "tga", "pcx", "dds", "hdr", "qoi",
        "pbm", "pgm", "ppm", "pam", "pfm", "pnm",
        "sgi", "ico", "cur", "dpx", "fits", "fts", "dib"
    )

    @JvmField
    val audioFileType = setOf(
        "mp3", "4mp", "aup", "ogg", "oga", "opus", "spx", "3ga", "m4b", "wav", "wave", "acc",
        "m4a", "flac", "aac", "wma", "aiff", "aif", "aifc", "amr", "awb", "midi", "mid",
        "ac3", "eac3", "dts", "alac", "ape", "wv", "mka", "mp2", "mpa"
    )

    @JvmField
    val apkBundleFileType = setOf("apks", "xapk", "apkm")

}