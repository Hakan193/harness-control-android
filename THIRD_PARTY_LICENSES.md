# Third-party licences

Harness Control itself is licensed under the Apache License 2.0 (see [LICENSE](LICENSE)). The release APK (0.9.5, versionCode 25)
contains the third-party parts listed here. This file gives the licence text and the copyright lines of every part whose licence asks
for them to be passed on, and the version and source of each text. It is shipped with the source and as a separate file next to the APK on the release page.

How it was made, so that it can be checked:

- The list of Java and Kotlin libraries is the CycloneDX list that `./gradlew sbom` writes for the release APK (`releaseRuntimeClasspath`, 183 entries). The licence of each library is the one its POM names (parent POM where the library POM is silent).
- The native libraries are the `lib/<abi>/*.so` files of the release APK; the arm64-v8a files were compared by SHA-256 with the files in the AARs named in Section 3 and are identical. What is inside them was taken from the build scripts and sources of the libraries that contain them, and from strings in the files.
- Every licence text below is copied unchanged from the source named above it (a tag or commit of the project, the packaged file of the exact released library, or the licence's own site). Nothing was typed from memory. Where a text contains the unmodified Apache License 2.0, that block is replaced by a marker line (checked by comparison with Section 1).
- Anything that could not be tied to an exact version or source is listed in "What is not established" at the end.

No GPL or AGPL licensed part was found. JNA is offered under "Apache-2.0 OR LGPL-2.1-or-later"; this project uses and passes it on under the Apache-2.0 option. (The JNA library file also carries its own `META-INF/LGPL2.1`, which the APK contains.)

## Contents

1. Apache License 2.0 (applies to all parts marked Apache-2.0)
2. Table of the Java and Kotlin libraries in the APK
3. Table of the native libraries in the APK and what is inside
4. Licence texts and notices of the parts that need them

## 1. Apache License 2.0

Source: https://www.apache.org/licenses/LICENSE-2.0.txt (the URL the POMs of the libraries name). Identical to the project's own `LICENSE`.

~~~~

                                 Apache License
                           Version 2.0, January 2004
                        http://www.apache.org/licenses/

   TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

   1. Definitions.

      "License" shall mean the terms and conditions for use, reproduction,
      and distribution as defined by Sections 1 through 9 of this document.

      "Licensor" shall mean the copyright owner or entity authorized by
      the copyright owner that is granting the License.

      "Legal Entity" shall mean the union of the acting entity and all
      other entities that control, are controlled by, or are under common
      control with that entity. For the purposes of this definition,
      "control" means (i) the power, direct or indirect, to cause the
      direction or management of such entity, whether by contract or
      otherwise, or (ii) ownership of fifty percent (50%) or more of the
      outstanding shares, or (iii) beneficial ownership of such entity.

      "You" (or "Your") shall mean an individual or Legal Entity
      exercising permissions granted by this License.

      "Source" form shall mean the preferred form for making modifications,
      including but not limited to software source code, documentation
      source, and configuration files.

      "Object" form shall mean any form resulting from mechanical
      transformation or translation of a Source form, including but
      not limited to compiled object code, generated documentation,
      and conversions to other media types.

      "Work" shall mean the work of authorship, whether in Source or
      Object form, made available under the License, as indicated by a
      copyright notice that is included in or attached to the work
      (an example is provided in the Appendix below).

      "Derivative Works" shall mean any work, whether in Source or Object
      form, that is based on (or derived from) the Work and for which the
      editorial revisions, annotations, elaborations, or other modifications
      represent, as a whole, an original work of authorship. For the purposes
      of this License, Derivative Works shall not include works that remain
      separable from, or merely link (or bind by name) to the interfaces of,
      the Work and Derivative Works thereof.

      "Contribution" shall mean any work of authorship, including
      the original version of the Work and any modifications or additions
      to that Work or Derivative Works thereof, that is intentionally
      submitted to Licensor for inclusion in the Work by the copyright owner
      or by an individual or Legal Entity authorized to submit on behalf of
      the copyright owner. For the purposes of this definition, "submitted"
      means any form of electronic, verbal, or written communication sent
      to the Licensor or its representatives, including but not limited to
      communication on electronic mailing lists, source code control systems,
      and issue tracking systems that are managed by, or on behalf of, the
      Licensor for the purpose of discussing and improving the Work, but
      excluding communication that is conspicuously marked or otherwise
      designated in writing by the copyright owner as "Not a Contribution."

      "Contributor" shall mean Licensor and any individual or Legal Entity
      on behalf of whom a Contribution has been received by Licensor and
      subsequently incorporated within the Work.

   2. Grant of Copyright License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      copyright license to reproduce, prepare Derivative Works of,
      publicly display, publicly perform, sublicense, and distribute the
      Work and such Derivative Works in Source or Object form.

   3. Grant of Patent License. Subject to the terms and conditions of
      this License, each Contributor hereby grants to You a perpetual,
      worldwide, non-exclusive, no-charge, royalty-free, irrevocable
      (except as stated in this section) patent license to make, have made,
      use, offer to sell, sell, import, and otherwise transfer the Work,
      where such license applies only to those patent claims licensable
      by such Contributor that are necessarily infringed by their
      Contribution(s) alone or by combination of their Contribution(s)
      with the Work to which such Contribution(s) was submitted. If You
      institute patent litigation against any entity (including a
      cross-claim or counterclaim in a lawsuit) alleging that the Work
      or a Contribution incorporated within the Work constitutes direct
      or contributory patent infringement, then any patent licenses
      granted to You under this License for that Work shall terminate
      as of the date such litigation is filed.

   4. Redistribution. You may reproduce and distribute copies of the
      Work or Derivative Works thereof in any medium, with or without
      modifications, and in Source or Object form, provided that You
      meet the following conditions:

      (a) You must give any other recipients of the Work or
          Derivative Works a copy of this License; and

      (b) You must cause any modified files to carry prominent notices
          stating that You changed the files; and

      (c) You must retain, in the Source form of any Derivative Works
          that You distribute, all copyright, patent, trademark, and
          attribution notices from the Source form of the Work,
          excluding those notices that do not pertain to any part of
          the Derivative Works; and

      (d) If the Work includes a "NOTICE" text file as part of its
          distribution, then any Derivative Works that You distribute must
          include a readable copy of the attribution notices contained
          within such NOTICE file, excluding those notices that do not
          pertain to any part of the Derivative Works, in at least one
          of the following places: within a NOTICE text file distributed
          as part of the Derivative Works; within the Source form or
          documentation, if provided along with the Derivative Works; or,
          within a display generated by the Derivative Works, if and
          wherever such third-party notices normally appear. The contents
          of the NOTICE file are for informational purposes only and
          do not modify the License. You may add Your own attribution
          notices within Derivative Works that You distribute, alongside
          or as an addendum to the NOTICE text from the Work, provided
          that such additional attribution notices cannot be construed
          as modifying the License.

      You may add Your own copyright statement to Your modifications and
      may provide additional or different license terms and conditions
      for use, reproduction, or distribution of Your modifications, or
      for any such Derivative Works as a whole, provided Your use,
      reproduction, and distribution of the Work otherwise complies with
      the conditions stated in this License.

   5. Submission of Contributions. Unless You explicitly state otherwise,
      any Contribution intentionally submitted for inclusion in the Work
      by You to the Licensor shall be under the terms and conditions of
      this License, without any additional terms or conditions.
      Notwithstanding the above, nothing herein shall supersede or modify
      the terms of any separate license agreement you may have executed
      with Licensor regarding such Contributions.

   6. Trademarks. This License does not grant permission to use the trade
      names, trademarks, service marks, or product names of the Licensor,
      except as required for reasonable and customary use in describing the
      origin of the Work and reproducing the content of the NOTICE file.

   7. Disclaimer of Warranty. Unless required by applicable law or
      agreed to in writing, Licensor provides the Work (and each
      Contributor provides its Contributions) on an "AS IS" BASIS,
      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
      implied, including, without limitation, any warranties or conditions
      of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A
      PARTICULAR PURPOSE. You are solely responsible for determining the
      appropriateness of using or redistributing the Work and assume any
      risks associated with Your exercise of permissions under this License.

   8. Limitation of Liability. In no event and under no legal theory,
      whether in tort (including negligence), contract, or otherwise,
      unless required by applicable law (such as deliberate and grossly
      negligent acts) or agreed to in writing, shall any Contributor be
      liable to You for damages, including any direct, indirect, special,
      incidental, or consequential damages of any character arising as a
      result of this License or out of the use or inability to use the
      Work (including but not limited to damages for loss of goodwill,
      work stoppage, computer failure or malfunction, or any and all
      other commercial damages or losses), even if such Contributor
      has been advised of the possibility of such damages.

   9. Accepting Warranty or Additional Liability. While redistributing
      the Work or Derivative Works thereof, You may choose to offer,
      and charge a fee for, acceptance of support, warranty, indemnity,
      or other liability obligations and/or rights consistent with this
      License. However, in accepting such obligations, You may act only
      on Your own behalf and on Your sole responsibility, not on behalf
      of any other Contributor, and only if You agree to indemnify,
      defend, and hold each Contributor harmless for any liability
      incurred by, or claims asserted against, such Contributor by reason
      of your accepting any such warranty or additional liability.

   END OF TERMS AND CONDITIONS

   APPENDIX: How to apply the Apache License to your work.

      To apply the Apache License to your work, attach the following
      boilerplate notice, with the fields enclosed by brackets "[]"
      replaced with your own identifying information. (Don't include
      the brackets!)  The text should be enclosed in the appropriate
      comment syntax for the file format. We also recommend that a
      file or class name and description of purpose be included on the
      same "printed page" as the copyright notice for easier
      identification within third-party archives.

   Copyright [yyyy] [name of copyright owner]

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
~~~~

## 2. Java and Kotlin libraries in the APK

Licence as named by the library POM (parent POM or project repository where the POM is silent, as noted). All entries of the SBOM are listed (BOM entries carry no code).

| Group | Artifacts | Version | Licence |
|---|---|---|---|
| androidx.activity | activity, activity-compose, activity-ktx | 1.13.0 | Apache-2.0 |
| androidx.annotation | annotation, annotation-jvm | 1.10.0 | Apache-2.0 |
| androidx.annotation | annotation-experimental | 1.4.1 | Apache-2.0 |
| androidx.appcompat | appcompat, appcompat-resources | 1.8.0 | Apache-2.0 |
| androidx.arch.core | core-common, core-runtime | 2.2.0 | Apache-2.0 |
| androidx.autofill | autofill | 1.0.0 | Apache-2.0 |
| androidx.biometric | biometric | 1.4.0 | Apache-2.0 |
| androidx.camera | camera-camera2, camera-lifecycle, camera-video, camera-view | 1.4.2 | Apache-2.0 |
| androidx.camera | camera-core | 1.4.2 | Apache-2.0 (POM also names BSD for the libyuv part inside, see Section 3) |
| androidx.cardview | cardview | 1.0.0 | Apache-2.0 |
| androidx.collection | collection, collection-jvm, collection-ktx | 1.6.0 | Apache-2.0 |
| androidx.compose | compose-bom | 2026.11.01 | Apache-2.0 (BOM; POM names no licence, same AndroidX project as the other androidx entries) |
| androidx.compose.animation | animation, animation-android, animation-core, animation-core-android | 1.13.0 | Apache-2.0 |
| androidx.compose.foundation | foundation, foundation-android, foundation-layout, foundation-layout-android | 1.13.0 | Apache-2.0 |
| androidx.compose.material | material-ripple, material-ripple-android | 1.13.0 | Apache-2.0 |
| androidx.compose.material | material-icons-core, material-icons-core-android, material-icons-extended, material-icons-extended-android | 1.7.8 | Apache-2.0 |
| androidx.compose.material3 | material3, material3-android, material3-ripple, material3-ripple-android | 1.5.0 | Apache-2.0 |
| androidx.compose.runtime | runtime, runtime-android, runtime-annotation, runtime-annotation-android, runtime-retain, runtime-retain-android, runtime-saveable, runtime-saveable-android | 1.13.0 | Apache-2.0 |
| androidx.compose.ui | ui, ui-android, ui-geometry, ui-geometry-android, ui-graphics, ui-graphics-android, ui-text, ui-text-android, ui-tooling-preview, ui-tooling-preview-android, ui-unit, ui-unit-android, ui-util, ui-util-android | 1.13.0 | Apache-2.0 |
| androidx.concurrent | concurrent-futures, concurrent-futures-ktx | 1.1.0 | Apache-2.0 |
| androidx.constraintlayout | constraintlayout-core | 1.1.1 | Apache-2.0 |
| androidx.constraintlayout | constraintlayout | 2.2.1 | Apache-2.0 |
| androidx.coordinatorlayout | coordinatorlayout | 1.1.0 | Apache-2.0 |
| androidx.core | core-viewtree | 1.0.0 | Apache-2.0 |
| androidx.core | core, core-ktx | 1.19.1 | Apache-2.0 |
| androidx.cursoradapter | cursoradapter | 1.0.0 | Apache-2.0 |
| androidx.customview | customview-poolingcontainer | 1.0.0 | Apache-2.0 |
| androidx.customview | customview | 1.2.0 | Apache-2.0 |
| androidx.drawerlayout | drawerlayout | 1.1.1 | Apache-2.0 |
| androidx.dynamicanimation | dynamicanimation | 1.1.0 | Apache-2.0 |
| androidx.emoji2 | emoji2, emoji2-views-helper | 1.7.0 | Apache-2.0 |
| androidx.exifinterface | exifinterface | 1.3.2 | Apache-2.0 |
| androidx.fragment | fragment, fragment-ktx | 1.9.1 | Apache-2.0 |
| androidx.graphics | graphics-shapes, graphics-shapes-android | 1.0.1 | Apache-2.0 |
| androidx.graphics | graphics-path | 1.1.0 | Apache-2.0 |
| androidx.interpolator | interpolator | 1.0.0 | Apache-2.0 |
| androidx.lifecycle | lifecycle-common, lifecycle-common-java8, lifecycle-common-jvm, lifecycle-livedata, lifecycle-livedata-core, lifecycle-livedata-core-ktx, lifecycle-process, lifecycle-runtime, lifecycle-runtime-android, lifecycle-runtime-compose, lifecycle-runtime-compose-android, lifecycle-runtime-ktx, lifecycle-runtime-ktx-android, lifecycle-viewmodel, lifecycle-viewmodel-android, lifecycle-viewmodel-compose, lifecycle-viewmodel-compose-android, lifecycle-viewmodel-ktx, lifecycle-viewmodel-savedstate, lifecycle-viewmodel-savedstate-android | 2.11.1 | Apache-2.0 |
| androidx.loader | loader | 1.0.0 | Apache-2.0 |
| androidx.navigationevent | navigationevent, navigationevent-android, navigationevent-compose, navigationevent-compose-android | 1.1.0 | Apache-2.0 |
| androidx.profileinstaller | profileinstaller | 1.4.0 | Apache-2.0 |
| androidx.recyclerview | recyclerview | 1.2.1 | Apache-2.0 |
| androidx.resourceinspection | resourceinspection-annotation | 1.0.1 | Apache-2.0 |
| androidx.savedstate | savedstate, savedstate-android, savedstate-compose, savedstate-compose-android, savedstate-ktx | 1.5.0 | Apache-2.0 |
| androidx.startup | startup-runtime | 1.1.1 | Apache-2.0 |
| androidx.tracing | tracing, tracing-android, tracing-ktx | 2.0.0 | Apache-2.0 |
| androidx.transition | transition | 1.5.0 | Apache-2.0 |
| androidx.vectordrawable | vectordrawable, vectordrawable-animated | 1.1.0 | Apache-2.0 |
| androidx.versionedparcelable | versionedparcelable | 1.1.1 | Apache-2.0 |
| androidx.viewpager | viewpager | 1.0.0 | Apache-2.0 |
| androidx.viewpager2 | viewpager2 | 1.0.0 | Apache-2.0 |
| androidx.window | window, window-core, window-core-android | 1.5.0 | Apache-2.0 |
| asia.hombre | kyber, kyber-jvm | 2.1.0 | Apache-2.0 |
| asia.hombre | keccak | 2.3.0 | Apache-2.0 |
| asia.hombre | keccak-jvm | 2.5.1 | Apache-2.0 |
| com.alphacephei | vosk-android | 0.3.75 | Apache-2.0 |
| com.google.android.material | material | 1.14.0 | Apache-2.0 |
| com.google.auto.value | auto-value-annotations | 1.6.3 | Apache-2.0 (POM and parent POM silent; LICENSE.txt at tag auto-value-1.6.3 of https://github.com/google/auto is the Apache-2.0 text) |
| com.google.code.findbugs | jsr305 | 3.0.2 | Apache-2.0 |
| com.google.code.gson | gson | 2.13.2 | Apache-2.0 |
| com.google.crypto.tink | tink | 1.24.0 | Apache-2.0 |
| com.google.errorprone | error_prone_annotations | 2.41.0 | Apache-2.0 |
| com.google.guava | listenablefuture | 1.0 | Apache-2.0 (parent POM guava-parent 26.0-android) |
| com.google.protobuf | protobuf-java | 4.33.6 | BSD-3-Clause (parent POM protobuf-parent 4.33.6) |
| com.google.zxing | core | 3.5.3 | Apache-2.0 (parent POM zxing-parent 3.5.3) |
| io.github.nsk90 | kstatemachine-jvm | 0.39.1 | BSL-1.0 (Boost Software License 1.0) |
| io.kaitai | kaitai-struct-runtime | 0.11 | MIT |
| io.ktor | ktor-io, ktor-io-jvm, ktor-network, ktor-network-jvm, ktor-utils, ktor-utils-jvm | 3.6.2 | Apache-2.0 |
| net.java.dev.jna | jna | 5.18.1 | Apache-2.0 OR LGPL-2.1-or-later (used under Apache-2.0) |
| org.bouncycastle | bcprov-jdk18on | 1.80.2 | Bouncy Castle Licence (MIT style) |
| org.connectbot | termlib | 0.4.0 | Apache-2.0 |
| org.connectbot | jbcrypt | 1.0.2 | ISC |
| org.connectbot.sshlib | protocol, sshlib | 0.6.13 | Apache-2.0 |
| org.conscrypt | conscrypt-android | 2.10.0 | Apache-2.0 |
| org.jetbrains | annotations | 23.0.0 | Apache-2.0 |
| org.jetbrains.kotlin | kotlin-bom | 1.8.22 | Apache-2.0 |
| org.jetbrains.kotlin | kotlin-parcelize-runtime | 2.4.21 | Apache-2.0 |
| org.jetbrains.kotlin | kotlin-stdlib, kotlin-stdlib-common | 2.5.0 | Apache-2.0 |
| org.jetbrains.kotlinx | kotlinx-io-bytestring, kotlinx-io-bytestring-jvm, kotlinx-io-core, kotlinx-io-core-jvm | 0.9.3 | Apache-2.0 |
| org.jetbrains.kotlinx | kotlinx-coroutines-android, kotlinx-coroutines-bom, kotlinx-coroutines-core, kotlinx-coroutines-core-jvm, kotlinx-serialization-bom, kotlinx-serialization-core, kotlinx-serialization-core-jvm | 1.11.0 | Apache-2.0 |
| org.jspecify | jspecify | 1.0.0 | Apache-2.0 |
| org.kotlincrypto | error, error-jvm | 0.4.0 | Apache-2.0 |
| org.kotlincrypto.random | crypto-rand, crypto-rand-jvm | 0.6.0 | Apache-2.0 |
| org.slf4j | slf4j-api, slf4j-nop | 2.0.20 | MIT (POM silent; text is `META-INF/LICENSE.txt` inside the jar) |
| org.unifiedpush.android | connector | 3.3.6 | Apache-2.0 |

Not in the APK, only for tests (not distributed, no text needed): JUnit 4.13.2 (EPL-1.0), Hamcrest core 1.3 (BSD-3-Clause), Robolectric 4.14.1 (MIT), kotlinx-coroutines-test 1.11.0 (Apache-2.0), org.json:json 20240303, AndroidX benchmark and test libraries of the `macrobenchmark/` module.
Gradle wrapper (`gradle/wrapper/gradle-wrapper.jar`, Gradle 9.9.4, Apache-2.0) is part of the source repository, not of the APK.
Fonts (Geist, Geist Mono, Bricolage Grotesque, Literata; SIL Open Font License 1.1): the licence text with the copyright lines is `app/src/main/assets/licenses/OFL.txt` and is inside the APK (`assets/licenses/OFL.txt`).

## 3. Native libraries in the APK (`lib/arm64-v8a`, `lib/armeabi-v7a`, `lib/x86_64`)

| File | From | What is inside | Licences (text in Section 4) |
|---|---|---|---|
| `libvosk.so` | Vosk 0.3.75 (`com.alphacephei:vosk-android`) | Vosk, Kaldi, OpenFst, OpenBLAS (cblas only), CLAPACK with f2c runtime, libc++ | Apache-2.0, BSD-3-Clause, BSD-3-Clause (modified), f2c notice, LLVM |
| `libconscrypt_jni.so` | Conscrypt 2.10.0 | BoringSSL, libc++ and libc++abi | Apache-2.0, LLVM |
| `libjni_cb_term.so` | ConnectBot termlib 0.4.0 | libvterm (revision 847), libc++ and libc++abi | MIT, LLVM |
| `libjnidispatch.so` | JNA 5.18.1 | JNA native stub, libffi 3.4.4 | Apache-2.0 (elected), MIT |
| `libimage_processing_util_jni.so` | AndroidX CameraX 1.4.2 (`camera-core`) | libyuv (named by the POM) | Apache-2.0, BSD-3-Clause |
| `libandroidx.graphics.path.so` | AndroidX graphics-path 1.1.0 | AndroidX code | Apache-2.0 |
| `libsurface_util_jni.so` | AndroidX CameraX 1.4.2 | AndroidX code | Apache-2.0 |

## 4. Licence texts and notices

### 4.1 Vosk 0.3.75 (and the Vosk part of libvosk.so)

- Licence: Apache-2.0
- Source of the text: https://github.com/alphacep/vosk-api, commit 625e44c62607a3b48fec6d72a30118448909e83f (2025-12-08, the commit that sets version 0.3.75), file `COPYING`
- Note: The build script `android/lib/build-vosk.sh` at this commit builds OpenBLAS, CLAPACK, OpenFst and Kaldi into the library (entries 4.2 to 4.6).

Vosk `COPYING` is the Apache License 2.0 text and carries no copyright line (it differs from Section 1 only in one capitalisation and in not having the appendix). Section 1 applies.

### 4.2 OpenBLAS v0.3.20

- Licence: BSD-3-Clause
- Source of the text: https://github.com/xianyi/OpenBLAS (now OpenMathLib/OpenBLAS), tag v0.3.20 (commit 0b678b19dc03f2a999d6e038814c4c50b9640a4e), file `LICENSE`; version named in `build-vosk.sh` line 87

~~~~
Copyright (c) 2011-2014, The OpenBLAS Project
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

   1. Redistributions of source code must retain the above copyright
      notice, this list of conditions and the following disclaimer.

   2. Redistributions in binary form must reproduce the above copyright
      notice, this list of conditions and the following disclaimer in
      the documentation and/or other materials provided with the
      distribution.
   3. Neither the name of the OpenBLAS project nor the names of 
      its contributors may be used to endorse or promote products 
      derived from this software without specific prior written 
      permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE
LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE
USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
~~~~

### 4.3 CLAPACK 3.2.1 (LAPACK, University of Tennessee)

- Licence: BSD-3-Clause (modified, as written in the file)
- Source of the text: https://github.com/alphacep/clapack, branch `v3.2.1` (head f4e1647de96343fb20eea08a9d4f0e0d04c31c51 when read), file `COPYING`; named in `build-vosk.sh` line 93
- Note: The line `$COPYRIGHT$` and `$HEADER$` are in the original file.

~~~~
Copyright (c) 1992-2008 The University of Tennessee.  All rights reserved.

$COPYRIGHT$

Additional copyrights may follow

$HEADER$

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

- Redistributions of source code must retain the above copyright
  notice, this list of conditions and the following disclaimer. 
  
- Redistributions in binary form must reproduce the above copyright
  notice, this list of conditions and the following disclaimer listed
  in this license in the documentation and/or other materials
  provided with the distribution.
  
- Neither the name of the copyright holders nor the names of its
  contributors may be used to endorse or promote products derived from
  this software without specific prior written permission.
  
THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT  
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT 
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT  
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE. 
~~~~

### 4.4 f2c runtime (libf2c) inside CLAPACK

- Licence: permissive notice of AT&T, Lucent Technologies and Bellcore
- Source of the text: https://github.com/alphacep/clapack, branch `v3.2.1`, file `F2CLIBS/libf2c/Notice`

~~~~
/****************************************************************
Copyright 1990 - 1997 by AT&T, Lucent Technologies and Bellcore.

Permission to use, copy, modify, and distribute this software
and its documentation for any purpose and without fee is hereby
granted, provided that the above copyright notice appear in all
copies and that both that the copyright notice and this
permission notice and warranty disclaimer appear in supporting
documentation, and that the names of AT&T, Bell Laboratories,
Lucent or Bellcore or any of their entities not be used in
advertising or publicity pertaining to distribution of the
software without specific, written prior permission.

AT&T, Lucent and Bellcore disclaim all warranties with regard to
this software, including all implied warranties of
merchantability and fitness.  In no event shall AT&T, Lucent or
Bellcore be liable for any special, indirect or consequential
damages or any damages whatsoever resulting from loss of use,
data or profits, whether in an action of contract, negligence or
other tortious action, arising out of or in connection with the
use or performance of this software.
****************************************************************/
~~~~

### 4.5 OpenFst (Vosk fork)

- Licence: Apache-2.0
- Source of the text: https://github.com/alphacep/openfst, branch master (head 18e94e63870ebcf79ebb42b7035cd3cb626ec090 when read), file `COPYING`; cloned without a pinned revision by `build-vosk.sh` line 106
- Note: The licence text of OpenFst is the Apache License 2.0 (Section 1); `COPYING` holds the notice and copyright line only.

~~~~
Licensed under the Apache License, Version 2.0 (the "License");
you may not use these files except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

Copyright 2005-2020 Google LLC.
~~~~

### 4.6 Kaldi (Vosk branch `vosk-android`)

- Licence: Apache-2.0
- Source of the text: https://github.com/alphacep/kaldi, branch `vosk-android` (head 8b7fecf92b329b7253d9d1cd97898c8b13f9aef3 when read), file `COPYING`; cloned without a pinned revision by `build-vosk.sh` line 117

~~~~

 Update to legal notice, made Feb 2012, modified Sep 2013.  We would like to
 clarify that we are using a convention where multiple names in the Apache
 copyright headers, for example

  // Copyright 2009-2012  Yanmin Qian  Arnab Ghoshal
  //                2013  Vassil Panayotov

 does not signify joint ownership of copyright of that file, except in cases
 where all those names were present in the original release made in March 2011--
 you can use the version history to work this out, if this matters to you.
 Instead, we intend that those contributors who later modified the file, agree
 to release their changes under the Apache license.  The conventional way of
 signifying this is to duplicate the Apache headers at the top of each file each
 time a change is made by a different author, but this would quickly become
 impractical.

 Where the copyright header says something like:

 // Copyright    2013   Johns Hopkins University (author: Daniel Povey)

 it is because the individual who wrote the code was at that institution as an
 employee, so the copyright is owned by the university (and we will have checked
 that the contributions were in accordance with the open-source policies of the
 institutions concerned, including getting them vetted individually where
 necessary).  From a legal point of view the copyright ownership is that of the
 institution concerned, and the (author: xxx) in parentheses is just
 informational, to identify the actual person who wrote the code, and is not
 intended to have any legal implications.  In some cases, however, particularly
 early on, we just wrote the name of the university or company concerned,
 without the actual author's name in parentheses.  If you see something like

 //  Copyright  2009-2012   Arnab Ghoshal  Microsoft Corporation

 it does not imply that Arnab was working for Microsoft, it is because someone
 else contributed to the file while working at Microsoft (this would be Daniel
 Povey, in fact, who was working at Microsoft Research at the outset of the
 project).

 The list of authors of each file is in an essentially arbitrary order, but is
 often chronological if they contributed in different years.

 The original legal notice is below.  Note: we are continuing to modify it by
 adding the names of new contributors, but at any given time, the list may
 be out of date.

---
                          Legal Notices

Each of the files comprising Kaldi v1.0 have been separately licensed by
their respective author(s) under the terms of the Apache License v 2.0 (set
forth below).  The source code headers for each file specifies the individual
authors and source material for that file as well the corresponding copyright
notice.  For reference purposes only: A cumulative list of all individual
contributors and original source material as well as the full text of the Apache
License v 2.0 are set forth below.

Individual Contributors (in alphabetical order)

      Mohit Agarwal
      Tanel Alumae
      Gilles Boulianne
      Lukas Burget
      Dogan Can
      Guoguo Chen
      Gaofeng Cheng
      Cisco Corporation
      Pavel Denisov
      Ilya Edrenkin
      Ewald Enzinger
      Joachim Fainberg
      Daniel Galvez
      Pegah Ghahremani
      Arnab Ghoshal
      Ondrej Glembek
      Go Vivace Inc.
      Allen Guo
      Hossein Hadian
      Lv Hang
      Mirko Hannemann
      Hendy Irawan
      Navdeep Jaitly
      Johns Hopkins University
      Shiyin Kang
      Kirill Katsnelson
      Tom Ko
      Danijel Korzinek
      Gaurav Kumar
      Ke Li
      Matthew Maciejewski
      Vimal Manohar
      Yajie Miao
      Microsoft Corporation
      Petr Motlicek
      Xingyu Na
      Vincent Nguyen
      Lucas Ondel
      Vassil Panayotov
      Vijayaditya Peddinti
      Phonexia s.r.o.
      Ondrej Platek
      Daniel Povey
      Yanmin Qian
      Ariya Rastrow
      Saarland University
      Omid Sadjadi
      Petr Schwarz
      Yiwen Shao
      Nickolay V. Shmyrev
      Jan Silovsky
      Eduardo Silva
      Peter Smit
      David Snyder
      Alexander Solovets
      Georg Stemmer
      Pawel Swietojanski
      Jan "Yenda" Trmal
      Albert Vernon
      Karel Vesely
      Yiming Wang
      Shinji Watanabe
      Minhua Wu
      Haihua Xu
      Hainan Xu
      Xiaohui Zhang

Other Source Material

    This project includes a port and modification of materials from JAMA: A Java
  Matrix Package under the following notice: "This software is a cooperative
  product of The MathWorks and the National Institute of Standards and Technology
  (NIST) which has been released to the public domain." This notice and the
  original code is available at http://math.nist.gov/javanumerics/jama/

   This project includes a modified version of code published in Malvar, H.,
  "Signal processing with lapped transforms," Artech House, Inc., 1992.  The
  current copyright holder, Henrique S. Malvar, has given his permission for the
  release of this modified version under the Apache License 2.0.

  This project includes material from the OpenFST Library v1.2.7 available at
  http://www.openfst.org and released under the Apache License v. 2.0.

  [OpenFst COPYING file begins here]

    Licensed under the Apache License, Version 2.0 (the "License");
    you may not use these files except in compliance with the License.
    You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.

    Copyright 2005-2010 Google, Inc.

  [OpenFst COPYING file ends here]


 -------------------------------------------------------------------------

[... standard Apache License 2.0 text, identical to Section 1 of this file, omitted here; the rest of this file is verbatim ...]
~~~~

### 4.7 libc++ and libc++abi (LLVM), statically linked in `libvosk.so`, `libconscrypt_jni.so`, `libjni_cb_term.so`

- Licence: Apache-2.0 with LLVM Exceptions (the exceptions free object-form redistribution from sections 4(a), 4(b) and 4(d)); legacy UIUC and MIT text for the older parts
- Source of the text: https://github.com/llvm/llvm-project, tag llvmorg-19.1.0, files `libcxx/LICENSE.TXT` and `libcxxabi/LICENSE.TXT` (the two files are identical except for the name in one sentence; `libcxx` is shown)
- Note: The tag is the nearest release to the NDK toolchains that built the files (strings in the files: clang 18.0.4 for libvosk.so, clang 19.0.1 for the other two). The exact LLVM revision was not established.

~~~~
==============================================================================
The LLVM Project is under the Apache License v2.0 with LLVM Exceptions:
==============================================================================

[... standard Apache License 2.0 text, identical to Section 1 of this file, omitted here; the rest of this file is verbatim ...]


---- LLVM Exceptions to the Apache 2.0 License ----

As an exception, if, as a result of your compiling your source code, portions
of this Software are embedded into an Object form of such source code, you
may redistribute such embedded portions in such Object form without complying
with the conditions of Sections 4(a), 4(b) and 4(d) of the License.

In addition, if you combine or link compiled forms of this Software with
software that is licensed under the GPLv2 ("Combined Software") and if a
court of competent jurisdiction determines that the patent provision (Section
3), the indemnity provision (Section 9) or other Section of the License
conflicts with the conditions of the GPLv2, you may retroactively and
prospectively choose to deem waived or otherwise exclude such Section(s) of
the License, but only in their entirety and only with respect to the Combined
Software.

==============================================================================
Software from third parties included in the LLVM Project:
==============================================================================
The LLVM Project contains third party software which is under different license
terms. All such code will be identified clearly using at least one of two
mechanisms:
1) It will be in a separate directory tree with its own `LICENSE.txt` or
   `LICENSE` file at the top containing the specific license and restrictions
   which apply to that software, or
2) It will contain specific license and restriction terms at the top of every
   file.

==============================================================================
Legacy LLVM License (https://llvm.org/docs/DeveloperPolicy.html#legacy):
==============================================================================

The libc++ library is dual licensed under both the University of Illinois
"BSD-Like" license and the MIT license.  As a user of this code you may choose
to use it under either license.  As a contributor, you agree to allow your code
to be used under both.

Full text of the relevant licenses is included below.

==============================================================================

University of Illinois/NCSA
Open Source License

Copyright (c) 2009-2019 by the contributors listed in CREDITS.TXT

All rights reserved.

Developed by:

    LLVM Team

    University of Illinois at Urbana-Champaign

    http://llvm.org

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal with
the Software without restriction, including without limitation the rights to
use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies
of the Software, and to permit persons to whom the Software is furnished to do
so, subject to the following conditions:

    * Redistributions of source code must retain the above copyright notice,
      this list of conditions and the following disclaimers.

    * Redistributions in binary form must reproduce the above copyright notice,
      this list of conditions and the following disclaimers in the
      documentation and/or other materials provided with the distribution.

    * Neither the names of the LLVM Team, University of Illinois at
      Urbana-Champaign, nor the names of its contributors may be used to
      endorse or promote products derived from this Software without specific
      prior written permission.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.  IN NO EVENT SHALL THE
CONTRIBUTORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS WITH THE
SOFTWARE.

==============================================================================

Copyright (c) 2009-2014 by the contributors listed in CREDITS.TXT

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
~~~~

### 4.8 BoringSSL (inside `libconscrypt_jni.so`)

- Licence: Apache-2.0 (the test-suite Go licence below is not compiled into the library, as the file says)
- Source of the text: https://github.com/google/boringssl, tag 0.20261105.0 (commit 3dc4b63808921e914a3fb1fa61869abc3938781b), file `LICENSE`; the tag is the BoringSSL version Conscrypt 2.10.0 pins in `.github/workflows/ci.yml`
- Note: The BoringSSL snapshot used for the released binary was not confirmed. The `third_party/fiat` part of BoringSSL is also Apache-2.0.

~~~~

[... standard Apache License 2.0 text, identical to Section 1 of this file, omitted here; the rest of this file is verbatim ...]


Licenses for support code
-------------------------

Parts of the TLS test suite are under the Go license. This code is not included
in BoringSSL (i.e. libcrypto and libssl) when compiled, however, so
distributing code linked against BoringSSL does not trigger this license:

Copyright (c) 2009 The Go Authors. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

   * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
   * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
~~~~

### 4.9 Conscrypt 2.10.0

- Licence: Apache-2.0
- Source of the text: https://github.com/google/conscrypt, tag 2.10.0 (commit 1f4f0db6f26c176a83e0671865e800f063abd282), file `NOTICE` (the Apache licences of Netty and Apache Harmony named in it are the Apache License 2.0, Section 1)

~~~~
Copyright 2016 The Android Open Source Project

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

     http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

-----------------------------------------------------------------------
This product contains a modified portion of `Netty`, a configurable network
stack in Java, which can be obtained at:

  * LICENSE:
    * licenses/LICENSE.netty.txt (Apache License 2.0)
  * HOMEPAGE:
    * http://netty.io/

This product contains a modified portion of `Apache Harmony`, modular Java runtime,
which can be obtained at:

  * LICENSE:
    * licenses/LICENSE.harmony.txt (Apache License 2.0)
  * HOMEPAGE:
    * https://harmony.apache.org/
~~~~

### 4.10 libvterm (inside ConnectBot termlib 0.4.0, `libjni_cb_term.so`)

- Licence: MIT
- Source of the text: https://github.com/connectbot/termlib, tag 0.4.0 (commit d87fba64b948e504a24e6e41a20d6ecc01a38847), file `lib/src/main/cpp/libvterm/LICENSE`; the vendored copy is libvterm Bazaar revision 847 (`README.termlib`)

~~~~


The MIT License

Copyright (c) 2008 Paul Evans <leonerd@leonerd.org.uk>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
~~~~

### 4.11 libffi 3.4.4 (inside JNA 5.18.1, `libjnidispatch.so`)

- Licence: MIT
- Source of the text: https://github.com/java-native-access/jna, tag 5.18.1 (commit 3c493c1642b1555d541755e0984c968ba6c0f540), file `native/libffi/LICENSE`; version from `native/libffi/configure.ac`

~~~~
libffi - Copyright (c) 1996-2022  Anthony Green, Red Hat, Inc and others.
See source files for details.

Permission is hereby granted, free of charge, to any person obtaining
a copy of this software and associated documentation files (the
``Software''), to deal in the Software without restriction, including
without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to
permit persons to whom the Software is furnished to do so, subject to
the following conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED ``AS IS'', WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY
CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT,
TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
~~~~

### 4.12 JNA 5.18.1

- Licence: Apache-2.0 OR LGPL-2.1-or-later; used and passed on under Apache-2.0
- Source of the text: https://github.com/java-native-access/jna, tag 5.18.1, file `LICENSE`; the Apache-2.0 option is `AL2.0` (Section 1)

~~~~
SPDX-License-Identifier: Apache-2.0 OR LGPL-2.1-or-later

Java Native Access (JNA) is licensed under the LGPL, version 2.1
or later, or (from version 4.0 onward) the Apache License,
version 2.0.

You can freely decide which license you want to apply to the project.

You may obtain a copy of the LGPL License at:

http://www.gnu.org/licenses/licenses.html

A copy is also included in the downloadable source code package
containing JNA, in file "LGPL2.1", under the same directory
as this file.

You may obtain a copy of the Apache License at:

http://www.apache.org/licenses/

A copy is also included in the downloadable source code package
containing JNA, in file "AL2.0", under the same directory
as this file.

Commercial support may be available, please e-mail
twall[at]users[dot]sf[dot]net.
~~~~

### 4.13 libyuv (inside AndroidX CameraX `camera-core` 1.4.2, `libimage_processing_util_jni.so`)

- Licence: BSD-3-Clause
- Source of the text: https://chromium.googlesource.com/libyuv/libyuv, main at commit 21e4fed99f7985967d2f41349e6492a20ef7eef0 (libyuv version 1994), file `LICENSE`; the POM of camera-core names this project
- Note: The libyuv version inside CameraX 1.4.2 was not established; the text was read from the current main branch.

~~~~
Copyright 2011 The LibYuv Project Authors. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

  * Redistributions of source code must retain the above copyright
    notice, this list of conditions and the following disclaimer.

  * Redistributions in binary form must reproduce the above copyright
    notice, this list of conditions and the following disclaimer in
    the documentation and/or other materials provided with the
    distribution.

  * Neither the name of Google nor the names of its contributors may
    be used to endorse or promote products derived from this software
    without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
~~~~

### 4.14 Protocol Buffers Java (`com.google.protobuf:protobuf-java` 4.33.6)

- Licence: BSD-3-Clause
- Source of the text: https://github.com/protocolbuffers/protobuf, tag v33.6 (commit 6e1998413a5bca7c058b85999667893f167434bc), file `LICENSE`

~~~~
Copyright 2008 Google Inc.  All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

    * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
    * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
    * Neither the name of Google Inc. nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

Code generated by the Protocol Buffer compiler is owned by the owner
of the input file used when generating it.  This code is not
standalone and requires a support library to be linked with it.  This
support library is itself covered by the above license.
~~~~

### 4.15 SLF4J 2.0.20 (`slf4j-api`, `slf4j-nop`)

- Licence: MIT
- Source of the text: file `META-INF/LICENSE.txt` inside `slf4j-api-2.0.20.jar` from Maven Central (identical in `slf4j-nop-2.0.20.jar`)
- Note: The file at tag v_2.0.20 of https://github.com/qos-ch/slf4j reads "2004-2022 QOS.ch Sarl"; the text in the released jar is shown.

~~~~
Copyright (c) 2004-2023 QOS.ch
All rights reserved.

Permission is hereby granted, free  of charge, to any person obtaining
a  copy  of this  software  and  associated  documentation files  (the
"Software"), to  deal in  the Software without  restriction, including
without limitation  the rights to  use, copy, modify,  merge, publish,
distribute,  sublicense, and/or sell  copies of  the Software,  and to
permit persons to whom the Software  is furnished to do so, subject to
the following conditions:

The  above  copyright  notice  and  this permission  notice  shall  be
included in all copies or substantial portions of the Software.

THE  SOFTWARE IS  PROVIDED  "AS  IS", WITHOUT  WARRANTY  OF ANY  KIND,
EXPRESS OR  IMPLIED, INCLUDING  BUT NOT LIMITED  TO THE  WARRANTIES OF
MERCHANTABILITY,    FITNESS    FOR    A   PARTICULAR    PURPOSE    AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
OF CONTRACT, TORT OR OTHERWISE,  ARISING FROM, OUT OF OR IN CONNECTION
WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
~~~~

### 4.16 Kaitai Struct runtime for Java 0.11

- Licence: MIT
- Source of the text: https://github.com/kaitai-io/kaitai_struct_java_runtime, tag 0.11 (commit c7e2762445186d8151e6a9902c477fb6c63b045c), file `LICENSE`

~~~~
MIT License

Copyright (c) 2015-2025 Kaitai Project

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
~~~~

### 4.17 KStateMachine 0.39.1

- Licence: Boost Software License 1.0
- Source of the text: https://github.com/KStateMachine/kstatemachine, tag v0.39.1 (commit 06b8c764cd2e1e61c63b275fb4c608abc2c8a72f), file `LICENSE`

~~~~
Boost Software License - Version 1.0 - August 17th, 2003

Permission is hereby granted, free of charge, to any person or organization
obtaining a copy of the software and accompanying documentation covered by
this license (the "Software") to use, reproduce, display, distribute,
execute, and transmit the Software, and to prepare derivative works of the
Software, and to permit third-parties to whom the Software is furnished to
do so, all subject to the following:

The copyright notices in the Software and this entire statement, including
the above license grant, this restriction and the following disclaimer,
must be included in all copies of the Software, in whole or in part, and
all derivative works of the Software, unless such copies or derivative
works are solely in the form of machine-executable object code generated by
a source language processor.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE, TITLE AND NON-INFRINGEMENT. IN NO EVENT
SHALL THE COPYRIGHT HOLDERS OR ANYONE DISTRIBUTING THE SOFTWARE BE LIABLE
FOR ANY DAMAGES OR OTHER LIABILITY, WHETHER IN CONTRACT, TORT OR OTHERWISE,
ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER
DEALINGS IN THE SOFTWARE.
~~~~

### 4.18 jBCrypt (ConnectBot packaging `org.connectbot:jbcrypt` 1.0.2)

- Licence: ISC
- Source of the text: https://github.com/kruton/jbcrypt (the repository the POM names), branch main at commit 688e02589a295a50cd5d302b8ecd9c03830527b5, file `LICENSE`; the repository has no tag

~~~~
jBCrypt is subject to the following license:

/*
 * Copyright (c) 2006 Damien Miller <djm@mindrot.org>
 *
 * Permission to use, copy, modify, and distribute this software for any
 * purpose with or without fee is hereby granted, provided that the above
 * copyright notice and this permission notice appear in all copies.
 *
 * THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
 * WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
 * MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
 * ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
 * WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
 * ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
 * OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
 */
~~~~

### 4.19 Bouncy Castle `bcprov-jdk18on` 1.80.2

- Licence: Bouncy Castle Licence (MIT style)
- Source of the text: https://github.com/bcgit/bc-java, tag r1rv80v2, file `LICENSE.md` (identical in tags r1rv80 and r1rv80v1; the POM names https://www.bouncycastle.org/licence.html)
- Note: Which release tag matches 1.80.2 exactly was not established; the file is identical in all three tags.

~~~~
Copyright (c) 2000-2024 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org).
Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
associated documentation files (the "Software"), to deal in the Software without restriction,
including without limitation the rights to use, copy, modify, merge, publish, distribute,
sub license, and/or sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions: The above copyright notice and this
permission notice shall be included in all copies or substantial portions of the Software.

**THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT
OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.**
~~~~

### 4.20 Bouncy Castle sources inside ConnectBot sshlib 0.6.13 (SNTRUP761, Poly1305; taken from bcprov 1.87)

- Licence: MIT
- Source of the text: file `META-INF/LICENSE-bouncycastle.md` inside `sshlib-0.6.13.jar` from Maven Central (it is also inside the APK); the bcprov version is that of `third_party/bouncycastle/upstream.json` in https://github.com/connectbot/cbssh, tag v0.6.13

~~~~
MIT License (https://opensource.org/licenses/MIT)

Copyright (c) 2000-2026 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org).
Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
associated documentation files (the "Software"), to deal in the Software without restriction,
including without limitation the rights to use, copy, modify, merge, publish, distribute,
sub license, and/or sell copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions: The above copyright notice and this
permission notice shall be included in all copies or substantial portions of the Software.

**THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT
OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.**
~~~~

### 4.21 ZXing core 3.5.3 (NOTICE)

- Licence: Apache-2.0
- Source of the text: https://github.com/zxing/zxing, tag zxing-3.5.3, file `NOTICE`

~~~~
--------------------------------------------------------------------------------
NOTICES FOR BARCODE4J
--------------------------------------------------------------------------------

Barcode4J
Copyright 2002-2010 Jeremias Märki
Copyright 2005-2006 Dietmar Bürkle

Portions of this software were contributed under section 5 of the
Apache License. Contributors are listed under:
http://barcode4j.sourceforge.net/contributors.html

--------------------------------------------------------------------------------
NOTICES FOR JCOMMANDER
--------------------------------------------------------------------------------

Copyright 2010 Cedric Beust cedric@beust.com
~~~~

### 4.22 kotlinx-io 0.9.3 (NOTICE)

- Licence: Apache-2.0
- Source of the text: https://github.com/Kotlin/kotlinx-io, tag 0.9.3, file `NOTICE`

~~~~
   =========================================================================
   ==  NOTICE file corresponding to the section 4 d of                    ==
   ==  the Apache License, Version 2.0,                                   ==
   ==  in this case for the kotlinx-io library.                            ==
   =========================================================================

   kotlinx-io library.
   Copyright 2017-2023 JetBrains s.r.o and respective authors and developers
~~~~

### 4.23 Kotlin 2.5.0 (NOTICE, `kotlin-stdlib`)

- Licence: Apache-2.0
- Source of the text: https://github.com/JetBrains/kotlin, tag v2.5.0, file `license/NOTICE.txt`

~~~~
   =========================================================================
   ==  NOTICE file corresponding to the section 4 d of                    ==
   ==  the Apache License, Version 2.0,                                   ==
   ==  in this case for the Kotlin Compiler distribution.                 ==
   =========================================================================

   Kotlin Compiler
   Copyright 2010-2024 JetBrains s.r.o and respective authors and developers
~~~~

## What is not established

- OpenFst and Kaldi are cloned from branch heads without a pinned revision by `build-vosk.sh`; the texts were read from the heads named above, not from the revision that built `libvosk.so`.
- The BoringSSL snapshot, the libyuv version and the LLVM revision of the native libraries are not known exactly (see the notes in Section 4); the texts of these projects are long-standing and were read from the nearest source.
- `com.google.code.findbugs:jsr305` 3.0.2 is named Apache-2.0 by its POM; it holds annotations only.
- For the AndroidX, Compose, Material, Kotlin, kotlinx, Ktor, Tink, Gson, UnifiedPush, ConnectBot (sshlib, termlib), KotlinCrypto, kyber/keccak, JSpecify, error-prone, auto-value and JetBrains annotations libraries the licence is the one the POM names (Apache-2.0); their repositories were checked for a top-level NOTICE file at the default branch only (found for ZXing and kotlinx-io, shown above), not at the tag of each version.
- This file is not legal advice.
