# Android Open Source Project PinyinIME

Decoder and dictionary from the [LineageOS GitHub mirror](https://github.com/LineageOS/android_packages_inputmethods_PinyinIME/tree/a08d08cdea4319fb74b55289e1b4e1b1a5249bc2).
The bundled dictionary is `android/assets/private/pinyin/dict_pinyin.dat`.
The Apache 2.0 notice is packaged at `android/assets/www/licenses/ime/AOSP-PinyinIME-NOTICE.txt`.

Lingxi adds JNI bindings for sentence decoding and next-word prediction. The decoder reads fixed-width dictionary fields on ARM64, following [the AOSP compatibility change](https://android.googlesource.com/platform/packages/inputmethods/PinyinIME/+/c76bdf94eab1478bc148b9a38882cb95edaf51e3).
The user dictionary is disabled.

To rebuild the packaged ARM64 library with an Android NDK, run these commands from the project root in PowerShell.

```powershell
cmake -S android/native/pinyin -B build-pinyin -G Ninja -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release "-DCMAKE_TOOLCHAIN_FILE=$env:ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
cmake --build build-pinyin
```
