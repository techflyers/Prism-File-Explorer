package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMB2PacketHeader
import com.hierynomus.mssmb2.SMBApiException
import com.rapid7.client.dcerpc.RPCException
import com.rapid7.helper.smbj.io.SMB2Exception
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class RemoteConnectionsRobustnessTest {

    @Test
    fun smb2Ioctl3221225506TranslatesToClearAccessDeniedMessage() {
        val header = SMB2PacketHeader().apply {
            setMessageType(SMB2MessageCommandCode.SMB2_IOCTL)
            statusCode = 3221225506L // 0xC0000022 STATUS_ACCESS_DENIED
        }
        val raw = SMB2Exception(header, "expected=[STATUS_SUCCESS, STATUS_BUFFER_OVERFLOW]")
        assertTrue(raw.message!!.contains("3221225506"))

        val translated = LanRemoteClient.translateSmbException(
            raw,
            action = "listing SMB shares",
            isShareEnumeration = true
        )
        assertTrue(translated.message!!.contains("STATUS_ACCESS_DENIED"))
        assertTrue(translated.message!!.contains("/ShareName"))
        assertFalse(translated.message!!.contains("3221225506"))
    }

    @Test
    fun smbApiStatusesTranslateAppropriately() {
        val notFoundHeader = SMB2PacketHeader().apply {
            setMessageType(SMB2MessageCommandCode.SMB2_CREATE)
            statusCode = NtStatus.STATUS_OBJECT_NAME_NOT_FOUND.value
        }
        val notFound = LanRemoteClient.translateSmbException(
            SMBApiException(notFoundHeader, "missing"),
            action = "opening file"
        )
        assertTrue(notFound is FileNotFoundException)
        assertTrue(notFound.message!!.contains("STATUS_OBJECT_NAME_NOT_FOUND"))

        val logonHeader = SMB2PacketHeader().apply {
            setMessageType(SMB2MessageCommandCode.SMB2_SESSION_SETUP)
            statusCode = NtStatus.STATUS_LOGON_FAILURE.value
        }
        val logon = LanRemoteClient.translateSmbException(
            SMBApiException(logonHeader, "bad creds"),
            action = "authenticating"
        )
        assertTrue(logon.message!!.contains("STATUS_LOGON_FAILURE"))

        val badNetHeader = SMB2PacketHeader().apply {
            setMessageType(SMB2MessageCommandCode.SMB2_TREE_CONNECT)
            statusCode = NtStatus.STATUS_BAD_NETWORK_NAME.value
        }
        val badNet = LanRemoteClient.translateSmbException(
            SMBApiException(badNetHeader, "no share"),
            action = "connecting share"
        )
        assertTrue(badNet.message!!.contains("STATUS_BAD_NETWORK_NAME"))

        val rpcInvalidParam = LanRemoteClient.translateSmbException(
            RPCException("NetrShareEnum[1]", 0x57),
            action = "listing SMB shares",
            isShareEnumeration = true
        )
        assertTrue(rpcInvalidParam.message!!.contains("ERROR_INVALID_PARAMETER"))
        assertTrue(rpcInvalidParam.message!!.contains("/ShareName"))
    }

    @Test
    fun remotePathsParseEndpointHandlesSchemesPortsIpv6AndPaths() {
        val ftp = RemotePaths.parseEndpoint("ftp://192.168.1.10:2121/pub", configuredPort = 21, defaultPort = 21, acceptedSchemes = listOf("ftps", "ftp"))
        assertEquals("ftp", ftp.scheme)
        assertEquals("192.168.1.10", ftp.host)
        assertEquals(2121, ftp.port)
        assertEquals("pub", ftp.embeddedPath)

        val sftp = RemotePaths.parseEndpoint("sftp://alice@nas.local:2222/home/alice", configuredPort = 22, defaultPort = 22, acceptedSchemes = listOf("sftp", "ssh"))
        assertEquals("sftp", sftp.scheme)
        assertEquals("nas.local", sftp.host)
        assertEquals(2222, sftp.port)
        assertEquals("home/alice", sftp.embeddedPath)

        val ipv6 = RemotePaths.parseEndpoint("[fe80::1]:8443/dav", configuredPort = 443, defaultPort = 443, acceptedSchemes = listOf("https", "http"))
        assertEquals("fe80::1", ipv6.host)
        assertEquals(8443, ipv6.port)
        assertEquals("dav", ipv6.embeddedPath)
    }

    @Test
    fun webDavEndpointAvoidsDoublePortAndPreservesEmbeddedPath() {
        val conn = NetworkConnectionModel(
            id = "w1",
            name = "Nextcloud",
            type = "WebDav",
            host = "https://cloud.example.com:8443/remote.php/dav/files/alice",
            port = 80,
            username = "alice",
            password = "secret",
            rootPath = "/",
            protocol = "http"
        )
        val endpoint = WebDavRemoteClient.parseEndpoint(conn)
        assertEquals("https://cloud.example.com:8443", endpoint.baseUrl)
        assertEquals("/remote.php/dav/files/alice", endpoint.rootPath)
    }

    @Test
    fun webDavPropfindSkipsSelfRegardlessOfOrderAndHandlesMultiplePropstats() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>https://cloud.example.com:8443/dav/docs/docs/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/docs/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/docs/report%2Bfinal.pdf</D:href>
                <D:propstat>
                  <D:prop>
                    <D:missingprop/>
                  </D:prop>
                  <D:status>HTTP/1.1 404 Not Found</D:status>
                </D:propstat>
                <D:propstat>
                  <D:prop>
                    <D:getcontentlength>4096</D:getcontentlength>
                    <D:getlastmodified>2026-01-15T10:30:00Z</D:getlastmodified>
                  </D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val items = WebDavRemoteClient.parsePropfindXml(xml, "/dav/docs")
        assertEquals(2, items.size)

        val subDir = items[0]
        assertEquals("docs", subDir.name)
        assertTrue(subDir.isDirectory)
        assertEquals("/dav/docs/docs", subDir.path)

        val pdf = items[1]
        assertEquals("report+final.pdf", pdf.name)
        assertFalse(pdf.isDirectory)
        assertEquals(4096L, pdf.size)
        assertEquals("/dav/docs/report+final.pdf", pdf.path)
    }

    @Test(expected = Exception::class)
    fun webDavInvalidXmlThrowsInsteadOfReturningEmpty() {
        WebDavRemoteClient.parsePropfindXml("<html><body>Login required</body></html>", "/")
    }
}
