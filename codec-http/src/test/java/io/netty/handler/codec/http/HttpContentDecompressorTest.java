/*
 * Copyright 2019 The Netty Project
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

import io.netty.buffer.AbstractByteBufAllocator;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.UnpooledByteBufAllocator;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class HttpContentDecompressorTest {

    @Test
    public void testZipBombGzip() {
        testZipBomb("gzip");
    }

    @Test
    public void testZipBombDeflate() {
        testZipBomb("deflate");
    }

    private static void testZipBomb(String encoding) {
        int chunkSize = 1024 * 1024;
        int numberOfChunks = 256;
        int memoryLimit = chunkSize * 128;

        EmbeddedChannel compressionChannel = new EmbeddedChannel(new HttpContentCompressor());
        DefaultFullHttpRequest req = new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
        req.headers().set(HttpHeaders.Names.ACCEPT_ENCODING, encoding);
        compressionChannel.writeInbound(req);

        DefaultHttpResponse response = new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);
        response.headers().set(HttpHeaders.Names.TRANSFER_ENCODING, HttpHeaders.Values.CHUNKED);
        compressionChannel.writeOutbound(response);

        for (int i = 0; i < numberOfChunks; i++) {
            ByteBuf buffer = compressionChannel.alloc().buffer(chunkSize);
            buffer.writeZero(chunkSize);
            compressionChannel.writeOutbound(new DefaultHttpContent(buffer));
        }
        compressionChannel.writeOutbound(LastHttpContent.EMPTY_LAST_CONTENT);
        compressionChannel.finish();
        // 4.0's EmbeddedChannel has no releaseInbound().
        for (;;) {
            Object inbound = compressionChannel.readInbound();
            if (inbound == null) {
                break;
            }
            ReferenceCountUtil.release(inbound);
        }

        ByteBuf compressed = compressionChannel.alloc().buffer();
        HttpMessage message = null;
        while (true) {
            HttpObject obj = (HttpObject) compressionChannel.readOutbound();
            if (obj == null) {
                break;
            }
            if (obj instanceof HttpMessage) {
                message = (HttpMessage) obj;
            }
            if (obj instanceof HttpContent) {
                HttpContent content = (HttpContent) obj;
                compressed.writeBytes(content.content());
                content.release();
            }
        }

        final TrackingByteBufAllocator allocator = new TrackingByteBufAllocator();

        ZipBombIncomingHandler incomingHandler = new ZipBombIncomingHandler(allocator, memoryLimit);
        HttpContentDecompressor decompressor = new HttpContentDecompressor() {
            @Override
            protected EmbeddedChannel newContentDecoder(String contentEncoding) throws Exception {
                // The 4.0 decoder channel does not share the parent channel's allocator, so set it here.
                EmbeddedChannel decoder = super.newContentDecoder(contentEncoding);
                if (decoder != null) {
                    decoder.config().setAllocator(allocator);
                }
                return decoder;
            }
        };
        EmbeddedChannel decompressChannel = new EmbeddedChannel(decompressor, incomingHandler);
        decompressChannel.config().setAllocator(allocator);
        decompressChannel.writeInbound(message);
        decompressChannel.writeInbound(new DefaultLastHttpContent(compressed));

        Assert.assertEquals((long) chunkSize * numberOfChunks, incomingHandler.total);
    }

    /**
     * netty-buffer 4.0 has no allocator metrics, so count the capacity of the buffers this allocator handed out
     * that are not released yet.
     */
    private static final class TrackingByteBufAllocator extends AbstractByteBufAllocator {
        private final UnpooledByteBufAllocator delegate = new UnpooledByteBufAllocator(false);
        private final List<ByteBuf> allocated = new ArrayList<ByteBuf>();

        @Override
        protected ByteBuf newHeapBuffer(int initialCapacity, int maxCapacity) {
            return track(delegate.heapBuffer(initialCapacity, maxCapacity));
        }

        @Override
        protected ByteBuf newDirectBuffer(int initialCapacity, int maxCapacity) {
            return track(delegate.directBuffer(initialCapacity, maxCapacity));
        }

        @Override
        public boolean isDirectBufferPooled() {
            return false;
        }

        private ByteBuf track(ByteBuf buf) {
            allocated.add(buf);
            return buf;
        }

        long usedMemory() {
            long used = 0;
            for (Iterator<ByteBuf> i = allocated.iterator(); i.hasNext();) {
                ByteBuf buf = i.next();
                if (buf.refCnt() == 0) {
                    i.remove();
                } else {
                    used += buf.capacity();
                }
            }
            return used;
        }
    }

    private static final class ZipBombIncomingHandler extends ChannelInboundHandlerAdapter {
        final TrackingByteBufAllocator allocator;
        final int memoryLimit;
        long total;

        ZipBombIncomingHandler(TrackingByteBufAllocator allocator, int memoryLimit) {
            this.allocator = allocator;
            this.memoryLimit = memoryLimit;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            Assert.assertTrue(allocator.usedMemory() < memoryLimit);

            if (msg instanceof HttpContent) {
                HttpContent buf = (HttpContent) msg;
                total += buf.content().readableBytes();
                buf.release();
            }
        }
    }
}
