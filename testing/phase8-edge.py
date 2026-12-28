"""Ephemeral HTTPS origin simulator. Only inside the internal rehearsal network."""
import http.client
import http.server
import os
import ssl


class Edge(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def handle_request(self):
        host = self.headers["Host"]
        if host == "ui.example.invalid":
            if not self.path.startswith("/assets/"):
                self.path = "/index.html"
            return super().do_GET()
        if host not in ("api.example.invalid", "ai.example.invalid"):
            return self.send_error(400)
        conn = http.client.HTTPConnection(os.environ[host.split(".")[0].upper()], 18091, timeout=100)
        try:
            if self.headers.get("Transfer-Encoding","").lower()=="chunked":
                body = bytearray()
                while True:
                    size = int(self.rfile.readline(128).split(b";")[0],16)
                    if size < 0 or len(body)+size > 65536:
                        return self.send_error(413)
                    body.extend(self.rfile.read(size))
                    if self.rfile.read(2)!=b"\r\n":
                        return self.send_error(400)
                    if size==0:
                        break
            else:
                body = self.rfile.read(int(self.headers.get("Content-Length",0)))
            forwarded = {k:v for k,v in self.headers.items() if k.lower() not in
                         ("connection","content-length","transfer-encoding","expect")}
            conn.request(self.command, self.path, bytes(body), forwarded)
            response = conn.getresponse()
            data = response.read()
            self.send_response(response.status)
            for field, value in response.getheaders():
                if field.lower() not in ("connection", "transfer-encoding", "content-length"):
                    self.send_header(field, value)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except OSError:
            self.send_error(503)
        finally:
            conn.close()

    do_GET = do_POST = do_PUT = do_OPTIONS = handle_request


os.chdir("/site")
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain("/crt", "/key")
server = http.server.ThreadingHTTPServer(("0.0.0.0",443), Edge)
server.socket = ctx.wrap_socket(server.socket, server_side=True)
server.serve_forever()
