#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GBRECOMP_COMMIT="9150f87d82fa98abcb6ea22329170463f9702eb8"
ENGINE_DIR="${GBRECOMP_SOURCE_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/gameport-studio/gb-recompiled-$GBRECOMP_COMMIT}"
ROM=""
OUTPUT=""
SDL2_SOURCE="${SDL2_SOURCE_DIR:-}"
PACKAGE=""
APP_NAME=""

usage() {
  cat <<'EOF'
GamePort Studio — GB / GBC native Android port builder

Usage:
  bash tools/build-gb-android-port.sh --rom GAME.gb|GAME.gbc --sdl2-source /path/to/SDL [options]

Options:
  --rom PATH            Local GB or GBC ROM you are authorized to use (required)
  --output PATH         Output directory (default: ./build/gb-<rom-name>)
  --sdl2-source PATH    SDL2 source checkout (or set SDL2_SOURCE_DIR)
  --package ID          Android application ID
  --app-name NAME       Android app label
  -h, --help            Show this help

The ROM and generated project stay on this machine. This script does not upload
ROMs or generated game code to GitHub.
EOF
}

while (($#)); do
  case "$1" in
    --rom) ROM="${2:?Missing value for --rom}"; shift 2 ;;
    --output) OUTPUT="${2:?Missing value for --output}"; shift 2 ;;
    --sdl2-source) SDL2_SOURCE="${2:?Missing value for --sdl2-source}"; shift 2 ;;
    --package) PACKAGE="${2:?Missing value for --package}"; shift 2 ;;
    --app-name) APP_NAME="${2:?Missing value for --app-name}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
done

if [[ -z "$ROM" ]]; then echo "ERROR: --rom is required." >&2; usage >&2; exit 2; fi
if [[ ! -f "$ROM" ]]; then echo "ERROR: ROM not found: $ROM" >&2; exit 2; fi
ROM_ABS="$(cd "$(dirname "$ROM")" && pwd)/$(basename "$ROM")"
if [[ -z "$SDL2_SOURCE" || ! -f "$SDL2_SOURCE/CMakeLists.txt" ]]; then
  echo "ERROR: Provide the root of an SDL2 source checkout with --sdl2-source or SDL2_SOURCE_DIR." >&2
  exit 2
fi
SDL2_SOURCE="$(cd "$SDL2_SOURCE" && pwd)"

for tool in git cmake ninja c++ python3 gradle; do
  command -v "$tool" >/dev/null 2>&1 || { echo "ERROR: Required tool not found: $tool" >&2; exit 2; }
done
if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
  echo "ERROR: Set ANDROID_HOME or ANDROID_SDK_ROOT before building an Android APK." >&2
  exit 2
fi

if [[ ! -d "$ENGINE_DIR/.git" ]]; then
  mkdir -p "$(dirname "$ENGINE_DIR")"
  git clone --filter=blob:none --no-checkout https://github.com/arcanite24/gb-recompiled.git "$ENGINE_DIR"
fi
if ! git -C "$ENGINE_DIR" cat-file -e "$GBRECOMP_COMMIT^{commit}" 2>/dev/null; then
  git -C "$ENGINE_DIR" fetch --depth 1 origin "$GBRECOMP_COMMIT"
fi
git -C "$ENGINE_DIR" checkout --detach "$GBRECOMP_COMMIT"
ACTUAL_COMMIT="$(git -C "$ENGINE_DIR" rev-parse HEAD)"
if [[ "$ACTUAL_COMMIT" != "$GBRECOMP_COMMIT" ]]; then
  echo "ERROR: GB Recompiled checkout is not the pinned revision." >&2
  echo "Expected: $GBRECOMP_COMMIT" >&2
  echo "Found:    $ACTUAL_COMMIT" >&2
  echo "Set GBRECOMP_SOURCE_DIR to a checkout at the pinned revision." >&2
  exit 2
fi

BUILD_DIR="$ENGINE_DIR/build-gameport-studio"
cmake -G Ninja -S "$ENGINE_DIR" -B "$BUILD_DIR" -DCMAKE_BUILD_TYPE=Release -DBUILD_TESTS=OFF
cmake --build "$BUILD_DIR" --target gbrecomp --parallel 2
GBRECOMP_BIN="$BUILD_DIR/bin/gbrecomp"
test -x "$GBRECOMP_BIN"

ROM_NAME="$(basename "$ROM_ABS")"; ROM_NAME="${ROM_NAME%.*}"
if [[ -z "$OUTPUT" ]]; then OUTPUT="$ROOT_DIR/build/gb-$ROM_NAME"; fi
mkdir -p "$(dirname "$OUTPUT")"
OUTPUT="$(cd "$(dirname "$OUTPUT")" && pwd)/$(basename "$OUTPUT")"

GEN_ARGS=( "$ROM_ABS" --output "$OUTPUT" --android )
if [[ -n "$PACKAGE" ]]; then GEN_ARGS+=( --android-package "$PACKAGE" ); fi
if [[ -n "$APP_NAME" ]]; then GEN_ARGS+=( --android-app-name "$APP_NAME" ); fi

echo "Generating native GB/GBC Android project..."
"$GBRECOMP_BIN" "${GEN_ARGS[@]}"
test -d "$OUTPUT/android"

# Patch missing runtime translation units in the pinned upstream Android template.
python3 - "$OUTPUT/android/app/jni/src/CMakeLists.txt" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1])
s = p.read_text()
needle = "    ${GBRT_DIR}/src/gbrt.c\n    ${GBRT_DIR}/src/differential.c"
replacement = "    ${GBRT_DIR}/src/gbrt.c\n    ${GBRT_DIR}/src/gbrt_data_mod.c\n    ${GBRT_DIR}/src/gbrt_hash.c\n    ${GBRT_DIR}/src/gbrt_host_configuration.c\n    ${GBRT_DIR}/src/gbrt_port.c\n    ${GBRT_DIR}/src/gbrt_presentation.c\n    ${GBRT_DIR}/src/gbrt_semantic.c\n    ${GBRT_DIR}/src/differential.c"
if needle not in s: raise SystemExit("Expected generated Android runtime source list was not found")
p.write_text(s.replace(needle, replacement, 1))
PY

# Add a native Android touch HUD to every generated game port.
# SDL's public key bridge accepts SDL keycodes (not Android KeyEvent constants).
python3 - "$OUTPUT/android/app/src/main/java" <<'PY'
import pathlib, sys
root = pathlib.Path(sys.argv[1])
files = list(root.rglob("GameActivity.java"))
if len(files) != 1:
    raise SystemExit(f"Expected exactly one generated GameActivity.java, found {len(files)}")
p = files[0]
p.write_text("""package __PACKAGE__;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import org.libsdl.app.SDLActivity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class GameActivity extends SDLActivity {
    private TouchHud touchHud;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (mLayout != null) {
            mLayout.post(() -> {
                if (touchHud == null && mLayout != null) {
                    touchHud = new TouchHud(GameActivity.this);
                    mLayout.addView(touchHud, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                }
            });
        }
    }

    private static final class TouchHud extends View implements Choreographer.FrameCallback {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Map<Integer, Integer> pointerKeys = new HashMap<>();
        private final Set<Integer> downKeys = new HashSet<>();
        private long fpsWindowStart;
        private int frameCount;
        private int fps;
        private float density;

        TouchHud(GameActivity activity) {
            super(activity);
            density = getResources().getDisplayMetrics().density;
            setFocusable(false);
            setClickable(true);
            Choreographer.getInstance().postFrameCallback(this);
        }

        private float d(float v) { return v * density; }

        @Override public void doFrame(long frameTimeNanos) {
            frameCount++;
            if (fpsWindowStart == 0) fpsWindowStart = frameTimeNanos;
            long elapsed = frameTimeNanos - fpsWindowStart;
            if (elapsed >= 1_000_000_000L) {
                fps = Math.round(frameCount * 1_000_000_000f / elapsed);
                frameCount = 0;
                fpsWindowStart = frameTimeNanos;
            }
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }

        private void keyDown(int key) {
            if (key != 0 && downKeys.add(key)) SDLActivity.onNativeKeyDown(key);
        }
        private void keyUp(int key) {
            if (key != 0 && downKeys.remove(key)) SDLActivity.onNativeKeyUp(key);
        }
        private void setPointerKey(int id, int key) {
            int old = pointerKeys.containsKey(id) ? pointerKeys.get(id) : 0;
            if (old == key) return;
            if (old != 0) keyUp(old);
            if (key != 0) { pointerKeys.put(id, key); keyDown(key); }
            else pointerKeys.remove(id);
        }

        private int keyAt(float x, float y) {
            float w = getWidth(), h = getHeight();
            float dx = x - w * 0.19f, dy = y - h * 0.75f;
            float radius = Math.min(w, h) * 0.19f;
            if (dx * dx + dy * dy <= radius * radius) {
                if (Math.abs(dx) > Math.abs(dy)) return dx < 0 ? 1073741904 : 1073741903;
                return dy < 0 ? 1073741906 : 1073741905;
            }
            float ax = x - w * 0.84f, ay = y - h * 0.72f;
            if (ax * ax + ay * ay < d(43) * d(43)) return 122; // A = Z
            float bx = x - w * 0.70f, by = y - h * 0.82f;
            if (bx * bx + by * by < d(43) * d(43)) return 120; // B = X
            if (y > h * 0.88f && x > w * 0.39f && x < w * 0.49f) return 8;  // Select
            if (y > h * 0.88f && x >= w * 0.51f && x < w * 0.61f) return 13; // Start
            return 0;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            int index = e.getActionIndex();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                int id = e.getPointerId(index);
                setPointerKey(id, keyAt(e.getX(index), e.getY(index)));
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < e.getPointerCount(); i++)
                    setPointerKey(e.getPointerId(i), keyAt(e.getX(i), e.getY(i)));
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP ||
                action == MotionEvent.ACTION_CANCEL) {
                if (action == MotionEvent.ACTION_CANCEL) {
                    for (int key : new HashSet<>(downKeys)) keyUp(key);
                    pointerKeys.clear();
                } else {
                    int id = e.getPointerId(index);
                    Integer key = pointerKeys.remove(id);
                    if (key != null) keyUp(key);
                }
                return true;
            }
            return true;
        }

        private void circle(Canvas c, float x, float y, float r, String label, boolean pressed) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(pressed ? 0xDDAA72FF : 0x887D68A8);
            c.drawCircle(x, y, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d(2));
            p.setColor(0xCCFFFFFF);
            c.drawCircle(x, y, r, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(d(22));
            p.setFakeBoldText(true);
            c.drawText(label, x, y + d(8), p);
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) * 0.075f;
            float cx = w * 0.19f, cy = h * 0.75f;
            // D-pad: four softly glowing directional pads.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x887D68A8);
            c.drawRoundRect(new RectF(cx-r*0.55f, cy-r*1.55f, cx+r*0.55f, cy+r*1.55f), d(12), d(12), p);
            c.drawRoundRect(new RectF(cx-r*1.55f, cy-r*0.55f, cx+r*1.55f, cy+r*0.55f), d(12), d(12), p);
            p.setColor(0xCCFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(d(20));
            c.drawText("▲", cx, cy-r*0.72f, p);
            c.drawText("▼", cx, cy+r*1.08f, p);
            c.drawText("◀", cx-r*0.85f, cy+d(7), p);
            c.drawText("▶", cx+r*0.85f, cy+d(7), p);
            circle(c, w*0.84f, h*0.72f, d(34), "A", downKeys.contains(122));
            circle(c, w*0.70f, h*0.82f, d(34), "B", downKeys.contains(120));
            circle(c, w*0.44f, h*0.91f, d(19), "SEL", downKeys.contains(8));
            circle(c, w*0.56f, h*0.91f, d(19), "START", downKeys.contains(13));
            // Compact translucent performance chip.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x990A0812);
            c.drawRoundRect(new RectF(w-d(92), d(12), w-d(12), d(42)), d(15), d(15), p);
            p.setColor(0xFFE7D8FF);
            p.setTextSize(d(13));
            p.setFakeBoldText(true);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(fps + " FPS", w-d(52), d(32), p);
            p.setFakeBoldText(false);
        }
    }
}
""".replace("__PACKAGE__", ".".join(p.parent.parts[p.parent.parts.index("java")+1:]) if "java" in p.parent.parts else "com.example").replace("super(GameActivity.this);", "super(GameActivity.this);"))
PY

echo "Compiling ARM64 Android APK..."
SDL2_SOURCE_DIR="$SDL2_SOURCE" gradle --no-daemon -p "$OUTPUT/android" :app:assembleDebug
APK="$OUTPUT/android/app/build/outputs/apk/debug/app-debug.apk"
test -s "$APK"
echo
echo "SUCCESS: $APK"
echo "Note: generated code uses static recompilation with interpreter fallback for unresolved code."
