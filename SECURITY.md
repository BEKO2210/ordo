# Security Policy

## Supported Versions

Only the latest version of Ordo receives security updates.

## What the vault protects

Vault files are encrypted with a key from the Android Keystore. The screen lock is asked for by Ordo before it opens the vault; the key itself is not bound to it, because removing the screen lock would then destroy every file. The vault keeps other apps and anyone holding the unlocked phone out. It does not protect against root access or code that runs inside Ordo's own process.

## Reporting a Vulnerability

Please email belkis.aslani@gmail.com instead of opening a public issue. You will get a reply within a few days.
