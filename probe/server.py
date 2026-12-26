import collections, http.server
asked = collections.Counter()
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == '/reset': asked.clear(); self.send_response(200); self.end_headers(); return
        asked[self.path] += 1
        if asked[self.path] <= 4: self.send_response(429); self.send_header('Content-Length', '0'); self.end_headers(); return
        body = b'<project><modelVersion>4.0.0</modelVersion><groupId>a</groupId><artifactId>b</artifactId><version>1</version></project>' if self.path.endswith('.pom') else b'jar'
        if not self.path.endswith(('.pom', '.jar')): self.send_response(404); self.send_header('Content-Length', '0'); self.end_headers(); return
        self.send_response(200); self.send_header('Content-Length', str(len(body))); self.end_headers(); self.wfile.write(body)
    do_HEAD = do_GET
http.server.ThreadingHTTPServer(('', 8765), H).serve_forever()
