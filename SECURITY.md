# Security Policy

## Supported Versions

Only the latest version of Ordo receives security updates.

## What the vault protects

Vault files are encrypted with a key from the Android Keystore. The screen lock is asked for by Ordo before it opens the vault; the key itself is not bound to it, because removing the screen lock would then destroy every file. The vault keeps out other apps and people who hold the unlocked phone but cannot pass its screen lock. A file you open from the vault in another app is readable for that app, which can keep a copy. While a file from the vault is open, the vault stays unlocked; it locks when you come back later than two minutes. It does not protect against root access or code that runs inside Ordo's own process.

## Reporting a Vulnerability

Please email belkis.aslani@gmail.com instead of opening a public issue. You will get a reply within a few days.
