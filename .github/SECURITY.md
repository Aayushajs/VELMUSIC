# Security

## Reporting a problem

Please don't open a public issue for a security problem.

- **Preferred:** [open a private advisory](https://github.com/Aayushajs/VELMUSIC/security/advisories/new) on GitHub. Only the maintainer can see it.

A useful report says what is affected (the app, the Listen Together and Social servers in `server/`, or the website), how to reproduce it, and what someone could do with it. A proof of concept helps; a fix is welcome but not expected.

You'll get a reply once the report has been read, and credit in the release notes when the fix ships, unless you'd rather stay unnamed. Please give the fix time to reach users before publishing details.

## What is covered

| | |
| :-- | :-- |
| **Supported** | The latest release, and `main` |
| **In scope** | The Android app, the code in `server/` |
| **Out of scope** | YouTube, Spotify, Discord and other services Sanayu talks to; report those to their owners. Modified or re-signed builds of Sanayu |

## Checking that an APK is genuine

Official releases are signed with one key. Its SHA-256 fingerprint is:

```
85:04:14:B1:3A:27:E0:3B:BD:43:9D:1C:AD:41:05:B7:55:8D:C1:D6:20:B5:98:64:89:FD:75:AF:1A:E8:23:35
```

Check a download with `apksigner verify --print-certs Sanayu-*.apk`. An APK with any other fingerprint was not built by this project.

## If you contribute

Keystores, passwords, `local.properties` and `google-services.json` stay out of the repository; `.gitignore` already covers them. If a secret is committed by mistake, say so straight away so it can be revoked. Deleting the commit is not enough.
