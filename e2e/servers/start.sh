#!/bin/bash
# The password comes in as PASSWORD; it is made up for each run.
set -e
echo "user:$PASSWORD" | chpasswd
printf '%s\n%s\n' "$PASSWORD" "$PASSWORD" | smbpasswd -s -a user
htpasswd -bc /etc/apache2/dav.passwd user "$PASSWORD"
/usr/sbin/sshd
apachectl start
proftpd
exec smbd --foreground --no-process-group --debug-stdout
