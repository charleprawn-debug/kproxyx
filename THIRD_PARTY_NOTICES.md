# Third-party notices

## Embedded Shizzi tethering engine

The `android/app/src/main/java/dev/shizzi` and `android/datapath` directories
include source adapted from [carlelieser/shizzi](https://github.com/carlelieser/shizzi),
licensed under the MIT License, copyright (c) 2026 Carlos Santos. Compatibility
backports in this change were compared against commit
`c22f24f577755fb5dd0414d2b4adc3199d5ef84d` (hotspot band fallback, downstream
classification/reselection, and VPN DNS selection). KProxyX keeps its existing
Binder integration and sharing controls rather than replacing the whole app.

MIT License

Copyright (c) 2026 Carlos Santos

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

## Embedded Shizuku-compatible server

The `android/shizuku-server` module contains modified source from the Shizuku and Shizuku-API projects, including the server, server-shared, starter, common, and UserService implementation used to provide the Binder transport for KProxyX.

Shizuku is distributed under the Apache License, Version 2.0. The copied and modified source is used under the same license. The upstream license text is available at <https://www.apache.org/licenses/LICENSE-2.0> and the upstream project is available at <https://github.com/RikkaApps/Shizuku>.

Copyright RikkaApps contributors. KProxyX-specific modifications are identified in the integration layer and package configuration.

The embedded server is launched as a separate `app_process` under the Android `shell` UID through Wireless ADB. The normal KProxyX application process does not claim shell privileges.
