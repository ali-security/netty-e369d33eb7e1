/*
 * Copyright 2026 The Netty Project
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
package io.netty.handler.codec.rtsp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.HttpObject;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.util.CharsetUtil;
import io.netty.util.ReferenceCountUtil;

import org.junit.Test;

public class RtspDecoderTest {

    @Test
    public void testRejectsTrailingNulInMethodName() {
        byte[] data = ("PLAY\u0000 rtsp://172.20.184.218:554/stream RTSP/1.0\r\n"
            + "CSeq: 1\r\n\r\n")
            .getBytes(CharsetUtil.ISO_8859_1);

        EmbeddedChannel ch = new EmbeddedChannel(new RtspRequestDecoder());
        ch.writeInbound(Unpooled.wrappedBuffer(data));

        HttpObject res = (HttpObject) ch.readInbound();
        assertNotNull(res);
        assertTrue(res instanceof HttpRequest);
        assertFalse(((HttpRequest) res).getDecoderResult().isSuccess());
        ReferenceCountUtil.release(res);

        finishAndReleaseAll(ch);
    }

    private static void finishAndReleaseAll(EmbeddedChannel ch) {
        ch.finish();
        for (;;) {
            Object msg = ch.readInbound();
            if (msg == null) {
                break;
            }
            ReferenceCountUtil.release(msg);
        }
    }
}
