"""Pretends to be a Tapo doorbell and writes how much sound it was sent."""
import hashlib, re, socket, sys, threading

heard = 0


def serve(c):
    global heard
    f = c.makefile("rb")

    def heads():
        h = {}
        while (line := f.readline().decode().strip()):
            k, _, v = line.partition(":")
            h[k.lower()] = v.strip()
        return h
    md5 = lambda *p: hashlib.md5(":".join(p).encode()).hexdigest()
    f.readline(), heads()
    c.sendall(b'HTTP/1.0 401 Unauthorized\r\nWWW-Authenticate: Digest realm="R",encrypt_type="3",qop="auth",nonce="N"\r\n\r\n')
    f.readline()
    a = dict(re.findall(r'(\w+)="([^"]*)"', heads().get("authorization", "")))
    secret = hashlib.sha256(b"tapo password").hexdigest().upper()
    if a.get("response") != md5(md5("admin", "R", secret), "N", "00000001", a.get("cnonce", ""), "auth", md5("POST", "/stream")):
        return c.close()
    c.sendall(b"HTTP/1.0 200 OK\r\n\r\n")
    while (line := f.readline()):
        if not line.startswith(b"--"):
            continue
        h = heads()
        b = f.read(int(h["content-length"]))
        if "json" in h["content-type"]:
            r = b'{"params":{"error_code":0,"session_id":"7"}}'
            c.sendall(b"----device-stream-boundary--\r\nContent-Type: application/json\r\nContent-Length: %d\r\n\r\n%s\r\n" % (len(r), r))
        else:
            heard += len(b)
            open(sys.argv[1], "w").write(str(heard))


server = socket.create_server(("0.0.0.0", 8800))
while True:
    threading.Thread(target=serve, args=(server.accept()[0],), daemon=True).start()
