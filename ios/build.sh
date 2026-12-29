#!/bin/bash
# ./build.sh core | kit-test | test | kit-ipa | ipa. Trừ core, việc nào cũng cần máy Mac; kit-* phải chạy trước.
set -euo pipefail
cd "$(dirname "$0")"
value() { grep "^$1=" ../version.properties | cut -d= -f2 | tr -d '\r '; }
name=$(value name); code=$(value code)
gradle() { for i in 1 2 3; do sh ../gradlew -p Core --console=plain -q "$@" && return; [ $i = 3 ] || sleep 10; done; return 1; } # mạng của máy dựng hay đứt
app() { xcodebuild -project XoaKhung.xcodeproj -scheme XoaKhung MARKETING_VERSION="$name" CURRENT_PROJECT_VERSION="$code" "$@"; }

case "$1" in
core) # chạy trên Linux: kết quả phải giống hệt bản Android
  gradle jvmTest linuxX64Test ;;
kit-test) gradle iosSimulatorArm64Test linkReleaseFrameworkIosSimulatorArm64 ;;
kit-ipa) gradle linkReleaseFrameworkIosArm64 ;;
test)
  phone=$(xcrun simctl list devices available | grep -E 'iPhone [0-9]+ Pro \(' | tail -1 | grep -oE '[0-9A-F-]{36}')
  echo "Máy ảo: $(xcrun simctl list devices available | grep "$phone")"
  (xcrun simctl boot "$phone" && xcrun simctl bootstatus "$phone" >/dev/null) & boot=$!
  xcodegen generate -q
  mkdir -p out/photos && swiftc -O Tests/make-photos.swift -o out/make-photos && out/make-photos out/photos
  app -destination 'generic/platform=iOS Simulator' -derivedDataPath build CODE_SIGN_IDENTITY=- -quiet build-for-testing
  wait $boot || xcrun simctl bootstatus "$phone" -b
  xcrun simctl addmedia "$phone" out/photos/*
  xcrun simctl install "$phone" build/Build/Products/Debug-iphonesimulator/XoaKhung.app
  xcrun simctl privacy "$phone" grant photos com.xoakhung.app
  # TẠM
  mkdir -p out/thu; tcc() { sqlite3 ~/Library/Developer/CoreSimulator/Devices/$phone/data/Library/TCC/TCC.db 'select service,client,auth_value from access' | sed 's/^/XK| quyen /'; }; tcc || true
  for n in 1 2 3 4 5 6 7 0 1; do
    pid=$(xcrun simctl launch "$phone" com.xoakhung.app -welcomed NO -thu $n | grep -oE '[0-9]+$'); sleep 9
    a=$(ps -o time= -p $pid); sleep 4; b=$(ps -o time= -p $pid); echo "XK| gioi thieu thu=$n CPU $a -> $b"
    xcrun simctl io "$phone" screenshot "out/thu/$n.png" >/dev/null 2>&1; xcrun simctl terminate "$phone" com.xoakhung.app
  done
  xcrun simctl io "$phone" recordVideo --codec h264 --force out/film.mp4 >/dev/null 2>&1 & film=$!
  failed=0
  app -destination "id=$phone" -derivedDataPath build -resultBundlePath out/result.xcresult CODE_SIGN_IDENTITY=- test-without-building > out/test.log 2>&1 || failed=1
  kill -INT $film; wait $film || true
  tcc || true # TẠM
  grep -E "error:|Test Case .*(passed|failed)|XoaKhung:|XK\|" out/test.log | head -80 || true
  xcrun xcresulttool export attachments --path out/result.xcresult --output-path out/shots || true
  rm -rf out/result.xcresult out/make-photos
  exit $failed ;;
ipa)
  xcodegen generate -q
  app -configuration Release -destination generic/platform=iOS -derivedDataPath build CODE_SIGNING_ALLOWED=NO -quiet build
  bundle=build/Build/Products/Release-iphoneos/XoaKhung.app
  # Chữ ký tạm: Sideloadly thay bằng chữ ký của người cài.
  codesign --force --sign - --timestamp=none "$bundle"
  codesign --verify --deep --strict "$bundle"
  [ "$(plutil -extract CFBundleShortVersionString raw "$bundle/Info.plist")" = "$name" ]
  [ "$(lipo -archs "$bundle/XoaKhung")" = arm64 ]
  rm -rf out/Payload && mkdir -p out/Payload && ditto "$bundle" out/Payload/XoaKhung.app
  (cd out && zip -qry "XoaKhung-$name.ipa" Payload && rm -rf Payload && ls -l ./*.ipa) ;;
esac
