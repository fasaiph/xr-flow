# Sourced by the build scripts. Finds an Android SDK with API 34 and a JDK 17+, from
# $ANDROID_HOME, Android Studio or Unity's Android module, and sets SDK, BT, JAR and JDK.
for SDK in "$ANDROID_HOME" "$ANDROID_SDK_ROOT" ~/Library/Android/sdk ~/Android/Sdk \
    $(ls -d /Applications/Unity/Hub/Editor/*/PlaybackEngines/AndroidPlayer/SDK 2>/dev/null | sort -r); do
  [ -n "$SDK" ] && [ -f "$SDK/platforms/android-34/android.jar" ] && [ -d "$SDK/build-tools" ] && break
  SDK=
done
if [ -z "$SDK" ]; then
  echo "No Android SDK with Android 14 (API 34) found." >&2
  echo "Install Android Studio, then in its SDK Manager tick Android 14.0 (API 34), or set ANDROID_HOME." >&2
  return 1
fi
BT=$(ls -d $SDK/build-tools/* | sort -V | tail -1)
JAR=$SDK/platforms/android-34/android.jar

for J in "$JAVA_HOME" "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "${SDK:h}/OpenJDK" \
    "$(/usr/libexec/java_home -v 17+ 2>/dev/null)"; do
  [ -n "$J" ] && [ -x "$J/bin/javac" ] && break
  J=
done
if [ -z "$J" ]; then
  echo "No JDK 17+ found. Install Android Studio (it includes one) or: brew install openjdk@17" >&2
  return 1
fi
export JAVA_HOME=$J PATH=$J/bin:$PATH
JDK=$J/bin
