package com.carevaplus.jarvis.tv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteAppLinkLaunchRequest;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteDirection;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteKeyInject;
import com.carevaplus.jarvis.tv.proto.RemoteProto.RemoteMessage;
import com.google.protobuf.InvalidProtocolBufferException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import org.junit.Test;

public class FramingTest {
    @Test public void keyInjectRoundTrips() throws Exception {
        RemoteMessage msg = RemoteMessage.newBuilder()
                .setRemoteKeyInject(RemoteKeyInject.newBuilder()
                        .setKeyCodeValue(24).setDirection(RemoteDirection.SHORT).build())
                .build();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Framing.write(out, msg);
        byte[] bytes = out.toByteArray();
        assertEquals(msg.getSerializedSize(), bytes[0]);
        assertEquals(1 + msg.getSerializedSize(), bytes.length);

        RemoteMessage back = Framing.read(new ByteArrayInputStream(bytes), RemoteMessage.parser());
        assertEquals(msg, back);
        assertEquals(24, back.getRemoteKeyInject().getKeyCodeValue());
        assertEquals(RemoteDirection.SHORT, back.getRemoteKeyInject().getDirection());
    }

    @Test public void threeHundredByteMessageHasTwoByteLength() throws Exception {
        StringBuilder link = new StringBuilder("https://example.com/");
        RemoteMessage msg;
        while (true) {
            msg = RemoteMessage.newBuilder().setRemoteAppLinkLaunchRequest(
                    RemoteAppLinkLaunchRequest.newBuilder().setAppLink(link.toString()).build()).build();
            if (msg.getSerializedSize() >= 300) break;
            link.append('x');
        }
        assertEquals(300, msg.getSerializedSize());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Framing.write(out, msg);
        byte[] bytes = out.toByteArray();
        assertEquals(302, bytes.length);
        assertEquals((byte) 0xAC, bytes[0]); // 300 = 0b10_0101100 -> 0xAC 0x02
        assertEquals((byte) 0x02, bytes[1]);
        assertEquals(msg, Framing.read(new ByteArrayInputStream(bytes), RemoteMessage.parser()));
    }

    @Test public void readsConsecutiveMessages() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int code = 19; code <= 22; code++) {
            Framing.write(out, RemoteMessage.newBuilder().setRemoteKeyInject(
                    RemoteKeyInject.newBuilder().setKeyCodeValue(code).build()).build());
        }
        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        for (int code = 19; code <= 22; code++) {
            assertEquals(code, Framing.read(in, RemoteMessage.parser()).getRemoteKeyInject().getKeyCodeValue());
        }
        assertThrows(EOFException.class, () -> Framing.read(in, RemoteMessage.parser()));
    }

    @Test public void lengthOverflowingIntIsRejected() {
        // 5th varint byte 0x10 would be bit 32: too long for a 32-bit length.
        byte[] bytes = {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x10};
        assertThrows(InvalidProtocolBufferException.class,
                () -> Framing.read(new ByteArrayInputStream(bytes), RemoteMessage.parser()));
    }

    @Test public void truncatedMessageIsEof() {
        byte[] bytes = {5, 0x52, 0x03};
        assertThrows(EOFException.class,
                () -> Framing.read(new ByteArrayInputStream(bytes), RemoteMessage.parser()));
    }
}
