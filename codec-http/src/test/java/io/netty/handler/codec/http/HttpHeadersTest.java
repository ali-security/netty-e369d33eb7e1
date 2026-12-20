/*
 * Copyright 2013 The Netty Project
 *
 * The Netty Project licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */
package io.netty.handler.codec.http;

import org.junit.Assert;
import org.junit.Test;

import java.util.List;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.Assert.assertThat;

public class HttpHeadersTest {

    @Test
    public void requestLineTokenValidationMustRejectInvalidTokens() throws Exception {
        String[] tokens = {
                "http://localhost/\r\n",
                "/r\r\n?q=1",
                "http://localhost/\r\n?q=1",
                "/r\r\n/?q=1",
                "http://localhost/\r\n/?q=1",
                "/r\r\n",
                "http://localhost/ HTTP/1.1\r\n\r\nPOST /p HTTP/1.1\r\n\r\n",
                "/r HTTP/1.1\r\n\r\nPOST /p HTTP/1.1\r\n\r\n",
                "GET ",
                " GET",
                "HTTP/ 1.1",
                "HTTP/\r0.9",
                "HTTP/\n1.1",
                "/a\tHTTP/1.0",
                "/admin\u0000/public",
                "/a\u000Bb",
                "/a\fb",
                "/a\u001Bb",
                "/a\u007Fb",
        };
        for (String token : tokens) {
            Assert.assertFalse(token, HttpHeaders.isEncodingSafeStartLineToken(token));
        }
    }

    @Test
    public void requestLineTokenValidationMustRejectAllControlCharactersSpaceAndDel() {
        for (char c = 0; c <= 0x20; c++) {
            Assert.assertFalse("0x" + Integer.toHexString(c), HttpHeaders.isEncodingSafeStartLineToken("/a" + c + "b"));
        }
        Assert.assertFalse(HttpHeaders.isEncodingSafeStartLineToken("/a\u007Fb"));
    }

    @Test
    public void requestLineTokenValidationMustAcceptValidTokens() {
        Assert.assertTrue(HttpHeaders.isEncodingSafeStartLineToken("/path/to/resource?q=1&r=2"));
        Assert.assertTrue(HttpHeaders.isEncodingSafeStartLineToken("http://localhost/\u00e9"));
        Assert.assertTrue(HttpHeaders.isEncodingSafeStartLineToken(""));
    }

    @Test
    public void defaultHttpRequestMustRejectControlCharactersInUri() {
        String[] ctls = { "\t", "\u0000", "\u000B", "\f", "\u001B", "\u007F" };
        for (String ctl : ctls) {
            try {
                new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/a" + ctl + "HTTP/1.0");
                Assert.fail("DefaultHttpRequest accepted 0x" + Integer.toHexString(ctl.charAt(0)));
            } catch (IllegalArgumentException expected) {
                // expected
            }
            try {
                new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/a" + ctl + "HTTP/1.0");
                Assert.fail("DefaultFullHttpRequest accepted 0x" + Integer.toHexString(ctl.charAt(0)));
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void testRemoveTransferEncodingIgnoreCase() {
        HttpMessage message = new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
        message.headers().set(HttpHeaders.Names.TRANSFER_ENCODING, "Chunked");
        HttpHeaders.removeTransferEncodingChunked(message);
        Assert.assertTrue(message.headers().isEmpty());
    }

    // Test for https://github.com/netty/netty/issues/1690
    @Test
    public void testGetOperations() {
        HttpHeaders headers = new DefaultHttpHeaders();
        headers.add("Foo", "1");
        headers.add("Foo", "2");

        Assert.assertEquals("1", headers.get("Foo"));

        List<String> values = headers.getAll("Foo");
        Assert.assertEquals(2, values.size());
        Assert.assertEquals("1", values.get(0));
        Assert.assertEquals("2", values.get(1));
    }

    @Test
    public void testEquansIgnoreCase() {
        assertThat(HttpHeaders.equalsIgnoreCase(null, null), is(true));
        assertThat(HttpHeaders.equalsIgnoreCase(null, "foo"), is(false));
        assertThat(HttpHeaders.equalsIgnoreCase("bar", null), is(false));
        assertThat(HttpHeaders.equalsIgnoreCase("FoO", "fOo"), is(true));
    }
}
