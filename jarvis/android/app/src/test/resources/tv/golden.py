"""Golden vector for TvPairingTest.secretMatchesAndroidTvRemote2.

Runs androidtvremote2's own pairing code (PairingProtocol.async_finish_pairing) against a fake
transport and prints the secret it sends, so the Java implementation is checked against the
library rather than against itself.

    python3 -m venv venv && venv/bin/pip install androidtvremote2==0.3.3
    venv/bin/python -I golden.py CLIENT_N SERVER_N [EXPONENT] [CODE]

Moduli and exponent are hex; EXPONENT defaults to 010001 and CODE to A1B2C3. A code whose first
byte does not match the hash makes the library raise InvalidAuth.
"""

import asyncio
import datetime
import os
import sys
import tempfile

from androidtvremote2.pairing import PairingProtocol
from androidtvremote2.polo_pb2 import OuterMessage
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID


def cert_for(modulus_hex: str, exponent_hex: str) -> x509.Certificate:
    """A certificate carrying the given public key, signed by a throwaway key."""
    public = rsa.RSAPublicNumbers(int(exponent_hex, 16), int(modulus_hex, 16)).public_key()
    signer = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "golden")])
    now = datetime.datetime.now(datetime.timezone.utc)
    return (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(public)
        .serial_number(1)
        .not_valid_before(now)
        .not_valid_after(now + datetime.timedelta(days=1))
        .sign(signer, hashes.SHA256())
    )


class FakeSsl:
    def __init__(self, der: bytes) -> None:
        self._der = der

    def getpeercert(self, binary_form: bool = False) -> bytes:
        return self._der


class FakeTransport:
    def __init__(self, server_der: bytes) -> None:
        self.written = bytearray()
        self._ssl = FakeSsl(server_der)

    def get_extra_info(self, name: str):
        return self._ssl if name == "ssl_object" else None

    def is_closing(self) -> bool:
        return False

    def write(self, data: bytes) -> None:
        self.written += data

    def close(self) -> None:
        pass


async def main(client_n: str, server_n: str, exponent: str, code: str) -> None:
    client_cert = cert_for(client_n, exponent)
    server_cert = cert_for(server_n, exponent)
    with tempfile.TemporaryDirectory() as tmp:
        certfile = os.path.join(tmp, "client.pem")
        with open(certfile, "wb") as f:
            f.write(client_cert.public_bytes(serialization.Encoding.PEM))
        loop = asyncio.get_running_loop()
        protocol = PairingProtocol(loop.create_future(), "Jarvis", certfile, loop)
        transport = FakeTransport(server_cert.public_bytes(serialization.Encoding.DER))
        protocol.connection_made(transport)
        finish = asyncio.ensure_future(protocol.async_finish_pairing(code))
        while not transport.written:
            if finish.done():
                finish.result()  # raises InvalidAuth for a code that does not match
            await asyncio.sleep(0.01)
        # Answer with SecretAck so the library finishes normally.
        ack = OuterMessage(protocol_version=2, status=OuterMessage.Status.STATUS_OK)
        ack.secret_ack.secret = b"\x00"
        protocol._handle_message(ack.SerializeToString())
        await finish

    data = bytes(transport.written)
    length, pos = 0, 0
    shift = 0
    while True:
        b = data[pos]
        length |= (b & 0x7F) << shift
        pos += 1
        shift += 7
        if not b & 0x80:
            break
    sent = OuterMessage()
    sent.ParseFromString(data[pos : pos + length])
    print(sent.secret.secret.hex().upper())


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) < 2:
        sys.exit(__doc__)
    asyncio.run(main(args[0], args[1], args[2] if len(args) > 2 else "010001", args[3] if len(args) > 3 else "A1B2C3"))
