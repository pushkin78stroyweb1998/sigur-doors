#!/usr/bin/env python3
"""Мини-имитация сервера Sigur OIF для проверки сетевого слоя в CI (127.0.0.1:3312).
Отвечает построчно, как настоящий сервер: LOGIN -> OK, GETAPLIST, GETAPINFO, ALLOWPASS."""
import shlex
import socketserver
import sys

POINTS = {
    3: ("Тестовая дверь", "ONLINE_NORMAL", "CLOSED"),
    2: ("Турникет", "ONLINE_NORMAL", "CLOSED"),
    23: ("Склад", "OFFLINE", "UNKNOWN"),
}
USER, PASSWORD = "ci-user", "ci pass"


class Handler(socketserver.StreamRequestHandler):
    def handle(self):
        logged = False
        for raw in self.rfile:
            line = raw.decode("utf-8").rstrip("\r\n")
            try:
                t = shlex.split(line)
            except ValueError:
                t = line.split()
            if not t:
                continue
            cmd = t[0]
            if cmd == "LOGIN":
                logged = len(t) >= 4 and t[2] == USER and t[3] == PASSWORD
                reply = "OK" if logged else "ERROR AUTH FAILED"
            elif not logged:
                reply = "ERROR NOT AUTHORIZED"
            elif cmd == "GETAPLIST":
                reply = "APLIST " + " ".join(str(i) for i in POINTS)
            elif cmd == "GETAPINFO" and len(t) > 1 and int(t[1]) in POINTS:
                n, s, d = POINTS[int(t[1])]
                reply = f'APINFO ID {t[1]} NAME "{n}" ZONEA 0 ZONEB 0 STATE {s} {d}'
            elif cmd == "ALLOWPASS" and len(t) > 1 and int(t[1]) in POINTS:
                reply = "OK" if POINTS[int(t[1])][1] != "OFFLINE" else "ERROR AP OFFLINE"
            else:
                reply = "ERROR UNKNOWN"
            print(f"<- {line if cmd != 'LOGIN' else 'LOGIN ***'}  -> {reply}", flush=True)
            self.wfile.write((reply + "\r\n").encode("utf-8"))


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 3312
    socketserver.ThreadingTCPServer.allow_reuse_address = True
    with socketserver.ThreadingTCPServer(("127.0.0.1", port), Handler) as srv:
        print(f"OIF mock on 127.0.0.1:{port}", flush=True)
        srv.serve_forever()
