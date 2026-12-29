# Third-party notices

## GameZ
The files in `app/src/main/java/com/scalelauncher/app/adb/` (certificate builder, key store, pairing
packet flow) include code adapted from GameZ, https://github.com/HM-dev3/GameZ, taken from the
revisions that were published under the MIT License (commit 63d05d2 up to the release before 1c337d6).
Later GameZ releases are closed source; nothing from them is used. The tweak list was written for this
app from the feature descriptions.

```
MIT License

Copyright (c) 2026 Hasib (HM-dev3)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## BoringSSL
`adb/Spake2.kt` is an independent Kotlin implementation of the SPAKE2 variant in BoringSSL
(Apache License 2.0), written from its source and tested against it.

## Conscrypt and Shizuku API
Used as libraries under the Apache License 2.0.
