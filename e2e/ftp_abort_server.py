#!/usr/bin/env python3
# Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later
"""A tiny FTP server for ftp-aborted-move.sh: ftp_abort_server.py PORT FOLDER

Serves the files of FOLDER to any login. A file whose name contains "abort" is cut in the middle: half of it is
sent, the data connection is closed and the answer is 426, as when a server's disk or line fails. DELE works, so a
client that takes the half for the whole really loses the file. Test only: no password, no TLS, no subfolders.
"""
import os
import socket
import socketserver
import sys
import time

PORT, FOLDER = int(sys.argv[1]), sys.argv[2]


class Session(socketserver.StreamRequestHandler):
    def say(self, line):
        self.wfile.write((line + "\r\n").encode())

    def data(self, payload, reply="226 Done"):
        self.say("150 Here it comes")
        connection, _ = self.listener.accept()
        with connection:
            connection.sendall(payload)
        self.listener.close()
        self.say(reply)

    def handle(self):
        self.listener = None
        self.say("220 Ordo test server")
        for raw in self.rfile:
            command, _, argument = raw.decode().strip().partition(" ")
            command = command.upper()
            path = os.path.join(FOLDER, os.path.basename(argument))
            if command == "USER":
                self.say("331 Password")
            elif command == "PASS":
                self.say("230 Welcome")
            elif command == "FEAT":
                self.say("211-Features\r\n MLST type*;size*;modify*;\r\n REST STREAM\r\n UTF8\r\n211 End")
            elif command == "PWD":
                self.say('257 "/"')
            elif command in ("PASV", "EPSV"):
                self.listener = socket.create_server(("0.0.0.0", 0))
                port = self.listener.getsockname()[1]
                host = self.connection.getsockname()[0].replace(".", ",")
                self.say(f"229 Extended (|||{port}|)" if command == "EPSV"
                         else f"227 Passive ({host},{port // 256},{port % 256})")
            elif command == "MLSD":
                self.data("".join(facts(os.path.join(FOLDER, n)) + f" {n}\r\n" for n in sorted(os.listdir(FOLDER))).encode())
            elif command == "MLST":
                if os.path.basename(argument) in ("", "/"):
                    self.say("250-Facts\r\n type=dir; /\r\n250 End")
                elif os.path.exists(path):
                    self.say(f"250-Facts\r\n {facts(path)} {argument}\r\n250 End")
                else:
                    self.say("550 No such file")
            elif command == "RETR" and os.path.exists(path):
                with open(path, "rb") as file:
                    content = file.read()
                if "abort" in os.path.basename(path):
                    self.data(content[:len(content) // 2], "426 Transfer aborted")
                else:
                    self.data(content)
            elif command == "DELE" and os.path.exists(path):
                os.remove(path)
                self.say("250 Deleted")
            elif command in ("RETR", "DELE"):
                self.say("550 No such file")
            elif command == "QUIT":
                self.say("221 Bye")
                return
            else:
                self.say("200 OK")


def facts(path):
    status = os.stat(path)
    return f"type=file;size={status.st_size};modify={time.strftime('%Y%m%d%H%M%S', time.gmtime(status.st_mtime))};"


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    Server(("0.0.0.0", PORT), Session).serve_forever()
