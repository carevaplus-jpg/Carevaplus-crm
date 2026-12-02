package com.carevaplus.jarvis.tv;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.MessageLite;
import com.google.protobuf.Parser;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Android TV Remote v2 framing: every protobuf message is preceded by its length as a varint
 * (androidtvremote2 base.py: _EncodeVarint(len) + bytes; _DecodeVarint on receive).
 */
public final class Framing {
    /** No TV message comes close; guards against allocating for a corrupt length. */
    static final int MAX_MESSAGE_BYTES = 1 << 20;

    private Framing() {}

    /** Writes the length-prefixed message in one write and flushes. */
    public static void write(OutputStream out, MessageLite msg) throws IOException {
        int size = msg.getSerializedSize();
        byte[] frame = new byte[varintSize(size) + size];
        int pos = 0;
        int n = size;
        while ((n & ~0x7F) != 0) {
            frame[pos++] = (byte) ((n & 0x7F) | 0x80);
            n >>>= 7;
        }
        frame[pos++] = (byte) n;
        System.arraycopy(msg.toByteArray(), 0, frame, pos, size);
        out.write(frame);
        out.flush();
    }

    /**
     * Reads one length-prefixed message.
     *
     * @throws EOFException if the stream ends before or inside the message
     * @throws InvalidProtocolBufferException if the length or the message is malformed
     */
    public static <T extends MessageLite> T read(InputStream in, Parser<T> parser) throws IOException {
        return parser.parseFrom(readFrame(in));
    }

    /**
     * Reads one length-prefixed message body without parsing it, so a caller can skip a body it
     * cannot parse and stay in step with the stream.
     *
     * @throws EOFException if the stream ends before or inside the message
     * @throws InvalidProtocolBufferException if the length is malformed
     */
    static byte[] readFrame(InputStream in) throws IOException {
        int length = readLength(in);
        byte[] body = new byte[length];
        int got = 0;
        while (got < length) {
            int r = in.read(body, got, length - got);
            if (r < 0) throw new EOFException("message cut off after " + got + " of " + length + " bytes");
            got += r;
        }
        return body;
    }

    private static int readLength(InputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = in.read();
            if (b < 0) throw new EOFException(shift == 0 ? "end of stream" : "length cut off");
            // The 5th byte may only carry the top 4 bits of a 32-bit length.
            if (shift == 28 && (b & 0x70) != 0) throw new InvalidProtocolBufferException("message length too long");
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                if (value < 0 || value > MAX_MESSAGE_BYTES) {
                    throw new InvalidProtocolBufferException("bad message length " + Integer.toUnsignedString(value));
                }
                return value;
            }
        }
        throw new InvalidProtocolBufferException("malformed message length");
    }

    private static int varintSize(int n) {
        int size = 1;
        while ((n & ~0x7F) != 0) {
            size++;
            n >>>= 7;
        }
        return size;
    }
}
