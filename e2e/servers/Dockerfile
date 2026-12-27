# OpenSSH, Samba, Apache WebDAV and ProFTPD over one folder (/srv/data), for the RealServer tests. Throwaway, test use only.
FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends openssh-server samba apache2 apache2-utils \
    proftpd-core \
    && rm -rf /var/lib/apt/lists/*
# The user who runs the tests: both sides write into the folder.
ARG TEST_UID=1000
RUN useradd -u "$TEST_UID" -m user && mkdir -p /run/sshd /srv/data /var/lock/dav && chown user /srv/data \
    && a2enmod dav dav_fs auth_basic rewrite && echo 'export APACHE_RUN_USER=user' >> /etc/apache2/envvars \
    && chown -R user /var/lock/dav /var/lib/apache2
COPY dav.conf /etc/apache2/sites-available/000-default.conf
COPY smb.conf /etc/samba/smb.conf
COPY proftpd.conf /etc/proftpd/proftpd.conf
COPY start.sh /start.sh
CMD ["bash", "/start.sh"]
