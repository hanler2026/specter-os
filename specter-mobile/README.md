# Specter Mobile prototype

This directory contains a web UI prototype and an Android WebView wrapper. It is not currently a working remote controller for Specter OS: the desktop gateway binds to 127.0.0.1 and does not accept phone connections over Wi-Fi.

Do not expose the desktop gateway on a network as a workaround. A supported companion flow needs authenticated device pairing, an explicit permission model, encrypted transport, and a tested API before it can control power, audio, or files. iOS packaging and support are not implemented.

The Android project has a separate build workflow in GitHub Actions. The APK artifact is a developer build and is not bundled into the OS image.
