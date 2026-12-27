package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 将 phone-ctl 与 bash 包装脚本释放到应用私有 filesDir/bin（不触碰 /data/local/tmp/agy/）。
 * 供 ACP 通道内的 shell 工具直接调用无障碍、分屏、SoM 截图与多步连招。
 */
object PhoneCtlInstaller {

    fun binDir(context: Context): String = File(context.filesDir, "bin").absolutePath

    fun tmpDir(context: Context): String = File(context.cacheDir, "phonectl_tmp").absolutePath

    fun ensureInstalled(context: Context): String {
        val bin = File(context.filesDir, "bin").apply { mkdirs() }
        File(context.cacheDir, "phonectl_tmp").mkdirs()

        val bridgeEnv = File(context.filesDir, "bridge.env").absolutePath
        val tmpPath = tmpDir(context)

        val phoneCtl = File(bin, "phone-ctl")
        phoneCtl.writeText(buildPhoneCtlScript(bridgeEnv, tmpPath, context.packageName, RuntimeEnv.homeDir(), RuntimeEnv.nativeBin()))
        phoneCtl.setReadable(true, false)
        phoneCtl.setExecutable(true, false)

        val bash = File(bin, "bash")
        bash.writeText(buildBashWrapper(bin.absolutePath))
        bash.setReadable(true, false)
        bash.setExecutable(true, false)

        return bin.absolutePath
    }

    private fun buildBashWrapper(binPath: String): String = """
#!/system/bin/sh
export PATH="$binPath:/system/bin:/system/xbin:/vendor/bin:${'$'}PATH"
while [ ${'$'}# -gt 0 ]; do
    case "${'$'}1" in
        --noprofile|--norc|--login|-l) shift ;;
        -lc|-cl) shift; exec /system/bin/sh -c "${'$'}@" ;;
        *) break ;;
    esac
done
exec /system/bin/sh "${'$'}@"
""".trimIndent() + "\n"

    private fun buildPhoneCtlScript(defaultBridgeEnv: String, defaultTmp: String, packageName: String, defaultAgyHome: String, defaultNative: String): String = """
#!/system/bin/sh
# agyapp phone-ctl - 通用极速无障碍/SoM 控屏引擎

# 包名用运行时真实包名（selfdev 自改版是 com.agyapp.client.selfdev），Activity 类名不随包名后缀变
SELF_PKG="$packageName"
SELF_ACT="$packageName/com.agyapp.client.MainActivity"
NATIVE_AGY="${'$'}{AGY_NATIVE_BIN:-$defaultNative}"
AGY_HOME="${'$'}{AGY_HOME:-$defaultAgyHome}"
ENV_FILE="${'$'}{AGY_BRIDGE_ENV:-$defaultBridgeEnv}"
TMP="${'$'}{AGY_TMP_DIR:-$defaultTmp}"
LAUNCH_MODE="${'$'}{AGY_LAUNCH_MODE:-SPLIT}"
mkdir -p "${'$'}TMP"

if [ -f "${'$'}ENV_FILE" ]; then
    . "${'$'}ENV_FILE"
fi

get_top_activity() {
    dumpsys activity activities 2>/dev/null | grep -E "topResumedActivity|mResumedActivity" | grep -v "${'$'}SELF_PKG" | head -n 1
}

get_top_pkg() {
    local act
    act=${'$'}(get_top_activity)
    printf '%s' "${'$'}act" | sed -n 's/.* u0 \([a-zA-Z0-9._]*\)\/.*/\1/p' | head -n 1
}

bridge_call() {
    local method="${'$'}1"
    local path="${'$'}2"
    local data="${'$'}3"
    if [ -z "${'$'}BRIDGE_PORT" ] || [ -z "${'$'}BRIDGE_TOKEN" ]; then
        return 1
    fi
    if command -v curl >/dev/null 2>&1; then
        local cfg rc
        cfg="${'$'}TMP/curlcfg.${'$'}${'$'}"
        ( umask 077; printf 'header = "X-FoldAgy-Token: %s"\n' "${'$'}BRIDGE_TOKEN" > "${'$'}cfg" ) 2>/dev/null
        if [ "${'$'}method" = "POST" ]; then
            printf '%s' "${'$'}data" | curl -sS --max-time 65 -K "${'$'}cfg" -X POST --data-binary @- "http://127.0.0.1:${'$'}BRIDGE_PORT${'$'}path"
        else
            curl -sS --max-time 15 -K "${'$'}cfg" "http://127.0.0.1:${'$'}BRIDGE_PORT${'$'}path"
        fi
        rc=${'$'}?
        rm -f "${'$'}cfg" 2>/dev/null
        return ${'$'}rc
    fi
    if command -v toybox >/dev/null 2>&1 && toybox nc --help >/dev/null 2>&1; then
        local len
        len=${'$'}(printf '%s' "${'$'}data" | wc -c | tr -d ' \r\n')
        {
            printf "%s %s HTTP/1.1\r\nHost: 127.0.0.1\r\nX-FoldAgy-Token: %s\r\nContent-Length: %s\r\nConnection: close\r\n\r\n%s" \
                "${'$'}method" "${'$'}path" "${'$'}BRIDGE_TOKEN" "${'$'}len" "${'$'}data"
        } | toybox nc 127.0.0.1 "${'$'}BRIDGE_PORT" | sed '1,/^\r*${'$'}/d'
        return 0
    fi
    return 1
}

vdisp_id() {
    local st
    st=${'$'}(bridge_call POST "/vdisplay/status" "" 2>/dev/null)
    case "${'$'}st" in
        "ON "*) printf '%s' "${'$'}{st#ON }" ;;
    esac
}

cmd_vdisplay() {
    case "${'$'}1" in
        on|start)
            bridge_call POST "/vdisplay/start" "" 2>/dev/null
            echo ""
            ;;
        off|stop)
            bridge_call POST "/vdisplay/stop" "" 2>/dev/null
            echo ""
            ;;
        status|"")
            bridge_call POST "/vdisplay/status" "" 2>/dev/null
            echo ""
            ;;
        *)
            echo "Usage: phone-ctl vdisplay {on|off|status}" >&2
            return 1
            ;;
    esac
}

cmd_info() {
    echo "=== SCREEN ==="
    wm size 2>/dev/null
    wm density 2>/dev/null
    echo "=== TOP_APP ==="
    get_top_activity
}

urlencode() {
    printf '%s' "${'$'}1" | sed -e 's/%/%25/g' -e 's/ /%20/g' -e 's/#/%23/g' -e 's/&/%26/g' -e 's/+/%2B/g' -e 's/?/%3F/g' -e 's/\//%2F/g' -e 's/:/%3A/g' -e 's/=/%3D/g' -e 's/"/%22/g' -e "s/'/%27/g"
}

dump_hybrid_ui() {
    local raw_img="${'$'}1"
    local top_pkg
    top_pkg=${'$'}(get_top_pkg)
    case "${'$'}top_pkg" in *[!A-Za-z0-9._]*|"") top_pkg="" ;; esac
    rm -f "${'$'}TMP/vh.txt"
    if [ -n "${'$'}top_pkg" ] && [ "${'$'}top_pkg" != "${'$'}SELF_PKG" ]; then
        dumpsys activity "${'$'}top_pkg" > "${'$'}TMP/vh.txt" 2>/dev/null
        chmod 644 "${'$'}TMP/vh.txt" 2>/dev/null
    fi
    local e_src e_vh e_pkg
    e_src=${'$'}(urlencode "${'$'}raw_img")
    e_vh=${'$'}(urlencode "${'$'}TMP/vh.txt")
    e_pkg=${'$'}(urlencode "${'$'}top_pkg")
    bridge_call GET "/parse_ui?src=${'$'}e_src&vh=${'$'}e_vh&pkg=${'$'}e_pkg" "" 2>/dev/null
}

quick_ui_summary() {
    local a11y nodes
    a11y=${'$'}(bridge_call GET "/a11y_ready" "" 2>/dev/null)
    echo "=== STATE ==="
    get_top_activity
    if [ "${'$'}a11y" = "1" ]; then
        nodes=${'$'}(bridge_call GET "/parse_ui" "" 2>/dev/null)
        case "${'$'}nodes" in
            TARGET_ENGINE=*)
                printf '%s\n' "${'$'}nodes" | head -n 50
                return 0
                ;;
        esac
    fi
    rm -f "${'$'}TMP/screen_quick.png"
    screencap -p "${'$'}TMP/screen_quick.png" 2>/dev/null
    chmod 644 "${'$'}TMP/screen_quick.png" 2>/dev/null
    nodes=${'$'}(dump_hybrid_ui "${'$'}TMP/screen_quick.png")
    rm -f "${'$'}TMP/screen_quick.png"
    printf '%s\n' "${'$'}nodes" | head -n 55
}

cmd_screen() {
    local a11y
    a11y=${'$'}(bridge_call GET "/a11y_ready" "" 2>/dev/null)

    NODES=""
    if [ "${'$'}a11y" = "1" ]; then
        NODES=${'$'}(bridge_call GET "/parse_ui" "" 2>/dev/null)
    fi

    local img="${'$'}TMP/screen_raw.png"
    local vd vcap=""
    rm -f "${'$'}img"
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then
        vcap=${'$'}(bridge_call POST "/vdisplay/capture?out=${'$'}img" "" 2>/dev/null)
    fi
    if [ "${'$'}vcap" != "OK" ] || [ ! -s "${'$'}img" ]; then
        bridge_call GET "/overlay/hide" "" >/dev/null 2>&1
        sleep 0.10
        screencap -p "${'$'}img" 2>/dev/null
        bridge_call GET "/overlay/show" "" >/dev/null 2>&1
    fi
    chmod 644 "${'$'}img" 2>/dev/null

    case "${'$'}NODES" in
        TARGET_ENGINE=*) ;;
        *)
            NODES=${'$'}(dump_hybrid_ui "${'$'}TMP/screen_raw.png")
            ;;
    esac

    echo "=== DEVICE ==="
    wm size 2>/dev/null
    get_top_activity

    echo "=== SCREENSHOT ==="
    META=${'$'}(bridge_call GET "/compress_screen?som=1&src=${'$'}TMP/screen_raw.png" "" 2>/dev/null)
    if [ -n "${'$'}META" ] && printf '%s' "${'$'}META" | grep -q "PATH="; then
        echo "${'$'}META"
        rm -f "${'$'}TMP/screen_raw.png"
    else
        echo "RAW_PNG=${'$'}TMP/screen_raw.png"
    fi

    echo "=== UI_NODES ==="
    if [ -n "${'$'}NODES" ]; then
        echo "${'$'}NODES"
    else
        echo "NO_NODES"
    fi
}

wait_ui_change() {
    local prev="${'$'}1"
    local max_ms="${'$'}{2:-850}"
    if [ -n "${'$'}prev" ] && [ "${'$'}prev" != "NONE" ]; then
        bridge_call GET "/wait_change?sig=${'$'}prev&max=${'$'}max_ms" "" >/dev/null 2>&1
    else
        sleep 0.14
    fi
}

cmd_tap() {
    local prev vd res rc
    prev=${'$'}(bridge_call GET "/ui_sig" "" 2>/dev/null)
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then
        res=${'$'}(bridge_call POST "/vdisplay/tap?x=${'$'}1&y=${'$'}2&long=0" "" 2>/dev/null)
        if [ "${'$'}res" != "OK" ]; then
            echo "TAP_UNSUPPORTED"
            return 1
        fi
    else
        bridge_call GET "/overlay/hide" "" >/dev/null 2>&1
        sleep 0.03
        input tap "${'$'}1" "${'$'}2"
        rc=${'$'}?
        bridge_call GET "/overlay/show" "" >/dev/null 2>&1
        if [ "${'$'}rc" -ne 0 ]; then
            echo "TAP_UNSUPPORTED"
            return "${'$'}rc"
        fi
        bridge_call POST "/fx/tap?x=${'$'}1&y=${'$'}2" "" >/dev/null 2>&1 &
    fi
    echo "TAPPED (${'$'}1, ${'$'}2)"
    wait_ui_change "${'$'}prev" 850
    quick_ui_summary
}

cmd_click() {
    local prev res
    prev=${'$'}(bridge_call GET "/ui_sig" "" 2>/dev/null)
    res=${'$'}(bridge_call POST "/node_click?id=${'$'}1" "" 2>/dev/null)
    case "${'$'}res" in
        CLICKED_A11Y*)
            echo "CLICKED_NODE [${'$'}1] (${'$'}res)"
            wait_ui_change "${'$'}prev" 850
            quick_ui_summary
            return 0
            ;;
        FALLBACK_TAP*)
            local x y
            x=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}2}')
            y=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}3}')
            cmd_tap "${'$'}x" "${'$'}y"
            return ${'$'}?
            ;;
        *)
            echo "NODE_NOT_FOUND [${'$'}1]，请先执行 phone-ctl screen" >&2
            return 1
            ;;
    esac
}

cmd_type() {
    local id="${'$'}1"
    shift
    local txt="${'$'}*"
    local set_res
    set_res=${'$'}(bridge_call POST "/node_set_text?id=${'$'}id" "${'$'}txt" 2>/dev/null)
    if [ "${'$'}set_res" = "SET_TEXT_OK" ]; then
        echo "SET_TEXT_A11Y [${'$'}id]: ${'$'}txt"
        sleep 0.14
        quick_ui_summary
        return 0
    fi
    cmd_click "${'$'}id" >/dev/null 2>&1 || return 1
    sleep 0.10
    cmd_text "${'$'}txt"
    sleep 0.14
    quick_ui_summary
}

cmd_send() {
    local id="${'$'}1"
    shift
    local txt="${'$'}*"
    local set_res
    set_res=${'$'}(bridge_call POST "/node_set_text?id=${'$'}id" "${'$'}txt" 2>/dev/null)
    if [ "${'$'}set_res" = "SET_TEXT_OK" ]; then
        echo "SET_TEXT_A11Y [${'$'}id]: ${'$'}txt"
    else
        local res
        res=${'$'}(bridge_call POST "/node_click?id=${'$'}id" "" 2>/dev/null)
        case "${'$'}res" in
            FALLBACK_TAP*)
                local x y
                x=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}2}')
                y=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}3}')
                input tap "${'$'}x" "${'$'}y"
                ;;
        esac
        sleep 0.10
        cmd_text "${'$'}txt"
    fi
    sleep 0.14
    local send_res
    send_res=${'$'}(bridge_call GET "/click_send" "" 2>/dev/null)
    case "${'$'}send_res" in
        SENT_A11Y*)
            echo "SENT_OK (${'$'}send_res)"
            ;;
        FALLBACK_TAP*)
            local sx sy
            sx=${'$'}(printf '%s' "${'$'}send_res" | awk '{print ${'$'}2}')
            sy=${'$'}(printf '%s' "${'$'}send_res" | awk '{print ${'$'}3}')
            input tap "${'$'}sx" "${'$'}sy"
            bridge_call POST "/fx/tap?x=${'$'}sx&y=${'$'}sy" "" >/dev/null 2>&1 &
            echo "SENT_TAPPED (${'$'}sx, ${'$'}sy)"
            ;;
        *)
            input keyevent 66
            echo "SENT_ENTER_KEY"
            ;;
    esac
    sleep 0.18
    quick_ui_summary
}

cmd_longpress() {
    local dur="${'$'}{3:-700}"
    local vd res rc
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then
        res=${'$'}(bridge_call POST "/vdisplay/tap?x=${'$'}1&y=${'$'}2&long=1" "" 2>/dev/null)
        if [ "${'$'}res" != "OK" ]; then
            echo "TAP_UNSUPPORTED"
            return 1
        fi
    else
        bridge_call GET "/overlay/hide" "" >/dev/null 2>&1
        sleep 0.05
        bridge_call POST "/fx/longpress?x=${'$'}1&y=${'$'}2&dur=${'$'}dur" "" >/dev/null 2>&1 &
        input swipe "${'$'}1" "${'$'}2" "${'$'}1" "${'$'}2" "${'$'}dur"
        rc=${'$'}?
        bridge_call GET "/overlay/show" "" >/dev/null 2>&1
        if [ "${'$'}rc" -ne 0 ]; then
            echo "TAP_UNSUPPORTED"
            return "${'$'}rc"
        fi
    fi
    echo "LONG_PRESSED (${'$'}1, ${'$'}2) ${'$'}dur ms"
}

cmd_swipe() {
    local dur="${'$'}{5:-320}"
    local vd res rc
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then
        res=${'$'}(bridge_call POST "/vdisplay/swipe?x1=${'$'}1&y1=${'$'}2&x2=${'$'}3&y2=${'$'}4&dur=${'$'}dur" "" 2>/dev/null)
        if [ "${'$'}res" != "OK" ]; then
            echo "TAP_UNSUPPORTED"
            return 1
        fi
    else
        bridge_call GET "/overlay/hide" "" >/dev/null 2>&1
        sleep 0.05
        bridge_call POST "/fx/swipe?x1=${'$'}1&y1=${'$'}2&x2=${'$'}3&y2=${'$'}4&dur=${'$'}dur" "" >/dev/null 2>&1 &
        input swipe "${'$'}1" "${'$'}2" "${'$'}3" "${'$'}4" "${'$'}dur"
        rc=${'$'}?
        bridge_call GET "/overlay/show" "" >/dev/null 2>&1
        if [ "${'$'}rc" -ne 0 ]; then
            echo "TAP_UNSUPPORTED"
            return "${'$'}rc"
        fi
    fi
    echo "SWIPED (${'$'}1,${'$'}2)->(${'$'}3,${'$'}4) ${'$'}dur ms"
}

cmd_text() {
    local txt="${'$'}*"
    RES=${'$'}(bridge_call POST "/clipboard" "${'$'}txt" 2>/dev/null)
    if [ "${'$'}RES" = "ok" ]; then
        sleep 0.08
        input keyevent 279
        echo "PASTED_UTF8: ${'$'}txt"
        return 0
    fi
    local esc
    esc=${'$'}(printf '%s' "${'$'}txt" | sed 's/ /%s/g')
    input text "${'$'}esc"
    echo "TYPED_ASCII: ${'$'}txt"
}

cmd_key() {
    local prev vd inp="input"
    prev=${'$'}(bridge_call GET "/ui_sig" "" 2>/dev/null)
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then inp="input -d ${'$'}vd"; fi
    case "${'$'}1" in
        HOME|home) ${'$'}inp keyevent 3 ;;
        BACK|back) ${'$'}inp keyevent 4 ;;
        RECENTS|recents) ${'$'}inp keyevent 187 ;;
        ENTER|enter) ${'$'}inp keyevent 66 ;;
        DEL|del|BACKSPACE) ${'$'}inp keyevent 67 ;;
        CLEAR|clear)
            ${'$'}inp keyevent 123
            ${'$'}inp keyevent --longpress 67 67 67 67 67
            ;;
        POWER|power) ${'$'}inp keyevent 26 ;;
        VOL_UP) ${'$'}inp keyevent 24 ;;
        VOL_DOWN) ${'$'}inp keyevent 25 ;;
        *) ${'$'}inp keyevent "${'$'}1" ;;
    esac
    echo "KEY ${'$'}1"
    wait_ui_change "${'$'}prev" 800
    quick_ui_summary
}

resolve_pkg() {
    local q="${'$'}1"
    case "${'$'}q" in
        *.*.*) echo "${'$'}q"; return 0 ;;
    esac
    local resolved
    resolved=${'$'}(bridge_call POST "/resolve_app" "${'$'}q" 2>/dev/null)
    case "${'$'}resolved" in
        ""|"NOT_FOUND"*)
            local hit
            hit=${'$'}(pm list packages 2>/dev/null | sed 's/package://g' | grep -i "${'$'}q" | head -n 1)
            if [ -n "${'$'}hit" ]; then echo "${'$'}hit"; else echo "${'$'}q"; fi
            ;;
        *)
            echo "${'$'}resolved"
            ;;
    esac
}

get_task_id_by_pkg() {
    dumpsys activity activities 2>/dev/null | grep "Task{" | grep "${'$'}1" | sed -n 's/.*#\([0-9][0-9]*\).*/\1/p' | head -n 1
}

is_inner_wide_screen() {
    local w
    w=${'$'}(wm size 2>/dev/null | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f1)
    [ -n "${'$'}w" ] && [ "${'$'}w" -ge 1600 ]
}

move_pkg_to_split_if_needed() {
    local pkg="${'$'}1"
    if [ "${'$'}LAUNCH_MODE" = "SPLIT" ] && is_inner_wide_screen && [ -n "${'$'}pkg" ] && [ "${'$'}pkg" != "${'$'}SELF_PKG" ]; then
        sleep 0.10
        local target_tid
        target_tid=${'$'}(get_task_id_by_pkg "${'$'}pkg")
        if [ -n "${'$'}target_tid" ]; then
            am start -n "${'$'}SELF_ACT" >/dev/null 2>&1
            sleep 0.14
            wm shell splitscreen moveToSideStage "${'$'}target_tid" 1 >/dev/null 2>&1
            sleep 0.18
            return 0
        fi
    fi
    return 1
}

cmd_app() {
    local pkg
    pkg=${'$'}(resolve_pkg "${'$'}1")
    local vd
    vd=${'$'}(vdisp_id)
    if [ -n "${'$'}vd" ]; then
        local comp
        comp=${'$'}(cmd package resolve-activity --brief "${'$'}pkg" 2>/dev/null | tail -n 1)
        case "${'$'}comp" in
            */*)
                am start --user 0 --display "${'$'}vd" -n "${'$'}comp" >/dev/null 2>&1
                ;;
            *)
                am start --user 0 --display "${'$'}vd" -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "${'$'}pkg" >/dev/null 2>&1
                ;;
        esac
        if [ ${'$'}? -ne 0 ]; then
            echo "LAUNCH_FAILED ${'$'}pkg (display=${'$'}vd)"
            return 1
        fi
        echo "LAUNCHED_VDISPLAY ${'$'}pkg (display=${'$'}vd)"
        return 0
    fi
    monkey -p "${'$'}pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    if [ ${'$'}? -ne 0 ]; then
        echo "LAUNCH_FAILED ${'$'}pkg"
        return 1
    fi
    if move_pkg_to_split_if_needed "${'$'}pkg"; then
        echo "LAUNCHED_SPLIT_RIGHT ${'$'}pkg (左屏=agy, 右屏=${'$'}pkg)"
        return 0
    fi
    echo "LAUNCHED ${'$'}pkg"
}

refresh_local_ui() {
    local a11y nodes
    a11y=${'$'}(bridge_call GET "/a11y_ready" "" 2>/dev/null)
    if [ "${'$'}a11y" = "1" ]; then
        nodes=${'$'}(bridge_call GET "/parse_ui" "" 2>/dev/null)
        case "${'$'}nodes" in
            TARGET_ENGINE=*) return 0 ;;
        esac
    fi
    rm -f "${'$'}TMP/screen_flow.png"
    screencap -p "${'$'}TMP/screen_flow.png" 2>/dev/null
    chmod 644 "${'$'}TMP/screen_flow.png" 2>/dev/null
    dump_hybrid_ui "${'$'}TMP/screen_flow.png" >/dev/null 2>&1
    rm -f "${'$'}TMP/screen_flow.png"
}

click_node_quiet() {
    local id="${'$'}1"
    local res
    res=${'$'}(bridge_call POST "/node_click?id=${'$'}id" "" 2>/dev/null)
    case "${'$'}res" in
        CLICKED_A11Y*) return 0 ;;
        FALLBACK_TAP*)
            local x y
            x=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}2}')
            y=${'$'}(printf '%s' "${'$'}res" | awk '{print ${'$'}3}')
            input tap "${'$'}x" "${'$'}y"
            bridge_call POST "/fx/tap?x=${'$'}x&y=${'$'}y" "" >/dev/null 2>&1 &
            return 0
            ;;
        *) return 1 ;;
    esac
}

swipe_target_down_once() {
    local tb x1 y1 x2 y2 cx sy ey
    tb=${'$'}(bridge_call GET "/target_bounds" "" 2>/dev/null)
    if [ -n "${'$'}tb" ] && [ "${'$'}tb" != "NO_BOUNDS" ]; then
        x1=${'$'}(printf '%s' "${'$'}tb" | awk '{print ${'$'}1}')
        y1=${'$'}(printf '%s' "${'$'}tb" | awk '{print ${'$'}2}')
        x2=${'$'}(printf '%s' "${'$'}tb" | awk '{print ${'$'}3}')
        y2=${'$'}(printf '%s' "${'$'}tb" | awk '{print ${'$'}4}')
        cx=${'$'}(( (x1 + x2) / 2 ))
        sy=${'$'}(( y1 + (y2 - y1) * 72 / 100 ))
        ey=${'$'}(( y1 + (y2 - y1) * 28 / 100 ))
    else
        cx=620; sy=1400; ey=550
    fi
    input swipe "${'$'}cx" "${'$'}sy" "${'$'}cx" "${'$'}ey" 300
    bridge_call POST "/fx/swipe?x1=${'$'}cx&y1=${'$'}sy&x2=${'$'}cx&y2=${'$'}ey&dur=300" "" >/dev/null 2>&1 &
}

flow_find_and_click() {
    local mode="${'$'}1"
    shift
    local target="${'$'}*"
    local check_chat="0"
    if [ "${'$'}mode" = "back" ]; then check_chat="1"; fi

    refresh_local_ui
    local found
    found=${'$'}(bridge_call POST "/find_node?check_chat=${'$'}check_chat" "${'$'}target" 2>/dev/null)

    case "${'$'}found" in
        FOUND*|ALREADY_OPEN*) ;;
        *)
            if [ "${'$'}mode" = "back" ]; then
                echo "  -> 未在当前页找到「${'$'}target」，自动 BACK 返回上一级重试..."
                input keyevent 4
                sleep 0.10
                refresh_local_ui
                found=${'$'}(bridge_call POST "/find_node?check_chat=0" "${'$'}target" 2>/dev/null)
            elif [ "${'$'}mode" = "scroll" ]; then
                local tries=0
                while [ "${'$'}tries" -lt 3 ]; do
                    tries=${'$'}((tries + 1))
                    swipe_target_down_once
                    sleep 0.20
                    refresh_local_ui
                    found=${'$'}(bridge_call POST "/find_node?check_chat=0" "${'$'}target" 2>/dev/null)
                    case "${'$'}found" in
                        FOUND*) break ;;
                    esac
                done
            else
                sleep 0.18
                refresh_local_ui
                found=${'$'}(bridge_call POST "/find_node?check_chat=0" "${'$'}target" 2>/dev/null)
            fi
            ;;
    esac

    case "${'$'}found" in
        ALREADY_OPEN*)
            echo "  -> 已位于「${'$'}target」页面，跳过重复点击"
            return 0
            ;;
        FOUND*)
            local nid
            nid=${'$'}(printf '%s' "${'$'}found" | awk '{print ${'$'}2}')
            click_node_quiet "${'$'}nid" || return 1
            echo "  -> 已点击「${'$'}target」(node #${'$'}nid)"
            sleep 0.20
            return 0
            ;;
        *)
            echo "  -> [FLOW_MISS] 未找到目标「${'$'}target」" >&2
            return 1
            ;;
    esac
}

flow_send_text_auto() {
    local do_send="${'$'}1"
    shift
    local txt="${'$'}*"
    refresh_local_ui
    local found
    found=${'$'}(bridge_call POST "/find_node?role=edit" "" 2>/dev/null)
    case "${'$'}found" in
        FOUND*)
            local eid
            eid=${'$'}(printf '%s' "${'$'}found" | awk '{print ${'$'}2}')
            local set_res
            set_res=${'$'}(bridge_call POST "/node_set_text?id=${'$'}eid" "${'$'}txt" 2>/dev/null)
            if [ "${'$'}set_res" != "SET_TEXT_OK" ]; then
                click_node_quiet "${'$'}eid" || return 1
                sleep 0.10
                cmd_text "${'$'}txt" >/dev/null
            fi
            if [ "${'$'}do_send" = "1" ]; then
                sleep 0.14
                local sres
                sres=${'$'}(bridge_call GET "/click_send" "" 2>/dev/null)
                case "${'$'}sres" in
                    SENT_A11Y*)
                        echo "  -> 已自动填入并发送「${'$'}txt」"
                        ;;
                    FALLBACK_TAP*)
                        local sx sy
                        sx=${'$'}(printf '%s' "${'$'}sres" | awk '{print ${'$'}2}')
                        sy=${'$'}(printf '%s' "${'$'}sres" | awk '{print ${'$'}3}')
                        input tap "${'$'}sx" "${'$'}sy"
                        bridge_call POST "/fx/tap?x=${'$'}sx&y=${'$'}sy" "" >/dev/null 2>&1 &
                        echo "  -> 已填入并点击发送键(${'$'}sx,${'$'}sy)发出「${'$'}txt」"
                        ;;
                    *)
                        input keyevent 66
                        echo "  -> 已填入并回车发送「${'$'}txt」"
                        ;;
                esac
                sleep 0.20
            else
                echo "  -> 已填入输入框「${'$'}txt」"
                sleep 0.14
            fi
            return 0
            ;;
        *)
            echo "  -> [FLOW_MISS] 当前页未检测到输入框({edit})" >&2
            return 1
            ;;
    esac
}

cmd_find_click() {
    local mode="normal"
    if [ "${'$'}1" = "--back" ]; then mode="back"; shift; fi
    if [ "${'$'}1" = "--scroll" ]; then mode="scroll"; shift; fi
    flow_find_and_click "${'$'}mode" "${'$'}@"
    local rc=${'$'}?
    quick_ui_summary
    return ${'$'}rc
}

cmd_send_any() {
    flow_send_text_auto "1" "${'$'}@"
    local rc=${'$'}?
    quick_ui_summary
    return ${'$'}rc
}

cmd_flow() {
    local spec="${'$'}*"
    local idx=0
    local step_file="${'$'}TMP/flow_steps.txt"
    printf '%s\n' "${'$'}spec" | awk '{
        n = split(${'$'}0, arr, "->")
        for (i = 1; i <= n; i++) {
            gsub(/^[ \t]+|[ \t]+${'$'}/, "", arr[i])
            if (length(arr[i]) > 0) print arr[i]
        }
    }' > "${'$'}step_file"

    local failed=0
    while IFS= read -r step; do
        [ -z "${'$'}step" ] && continue
        idx=${'$'}((idx + 1))
        local op="${'$'}{step%%:*}"
        local arg="${'$'}{step#*:}"
        echo "[FLOW ${'$'}idx] ${'$'}step"
        case "${'$'}op" in
            open)
                cmd_app "${'$'}arg" || { failed=1; break; }
                sleep 0.18
                ;;
            click)
                case "${'$'}arg" in
                    \#*)
                        local cid="${'$'}{arg#\#}"
                        click_node_quiet "${'$'}cid" || { failed=1; break; }
                        sleep 0.18
                        ;;
                    *)
                        flow_find_and_click "normal" "${'$'}arg" || { failed=1; break; }
                        ;;
                esac
                ;;
            find-back)
                flow_find_and_click "back" "${'$'}arg" || { failed=1; break; }
                ;;
            scroll-find)
                flow_find_and_click "scroll" "${'$'}arg" || { failed=1; break; }
                ;;
            send)
                flow_send_text_auto "1" "${'$'}arg" || { failed=1; break; }
                ;;
            type)
                flow_send_text_auto "0" "${'$'}arg" || { failed=1; break; }
                ;;
            tap)
                local tx ty
                tx=${'$'}(printf '%s' "${'$'}arg" | cut -d',' -f1 | tr -d ' ')
                ty=${'$'}(printf '%s' "${'$'}arg" | cut -d',' -f2 | tr -d ' ')
                if [ -n "${'$'}tx" ] && [ -n "${'$'}ty" ]; then
                    input tap "${'$'}tx" "${'$'}ty"
                    bridge_call POST "/fx/tap?x=${'$'}tx&y=${'$'}ty" "" >/dev/null 2>&1 &
                    sleep 0.14
                else
                    failed=1; break
                fi
                ;;
            paste)
                cmd_text "${'$'}arg" >/dev/null
                sleep 0.10
                ;;
            key)
                case "${'$'}arg" in
                    BACK|back) input keyevent 4 ;;
                    ENTER|enter) input keyevent 66 ;;
                    HOME|home) input keyevent 3 ;;
                    *) input keyevent "${'$'}arg" ;;
                esac
                sleep 0.18
                ;;
            wait)
                sleep "${'$'}arg"
                ;;
            *)
                echo "  -> [FLOW_ERR] 未知步骤动作: ${'$'}op" >&2
                failed=1
                break
                ;;
        esac
    done < "${'$'}step_file"
    rm -f "${'$'}step_file"

    if [ "${'$'}failed" -eq 0 ]; then
        echo "[FLOW_DONE] 全部 ${'$'}idx 步已在本地执行完成"
    else
        echo "[FLOW_STOPPED] 在第 ${'$'}idx 步中断，下方已附当前最新画面控件："
    fi
    quick_ui_summary
    return ${'$'}failed
}

cmd_goto() {
    local kind="${'$'}1"
    shift
    local val="${'$'}*"
    case "${'$'}kind" in
        url|web|网页)
            case "${'$'}val" in
                http://*|https://*) ;;
                *) echo "GOTO_URL_INVALID: 仅允许 http(s)://" >&2; return 1 ;;
            esac
            am start --user 0 -a android.intent.action.VIEW -d "${'$'}val" >/dev/null 2>&1
            echo "GOTO_URL: ${'$'}val"
            ;;
        alarm|闹钟)
            local h="${'$'}1" m="${'$'}2"
            shift 2 2>/dev/null || true
            local lbl="${'$'}{@:-agy 提醒}"
            am start --user 0 -a android.intent.action.SET_ALARM \
                --ei android.intent.extra.alarm.HOUR "${'$'}h" \
                --ei android.intent.extra.alarm.MINUTES "${'$'}m" \
                --es android.intent.extra.alarm.MESSAGE "${'$'}lbl" \
                --ez android.intent.extra.alarm.SKIP_UI true >/dev/null 2>&1
            echo "GOTO_ALARM: ${'$'}h:${'$'}m (${'$'}lbl)"
            return 0
            ;;
        settings|设置)
            local act="android.settings.SETTINGS"
            case "${'$'}val" in
                wifi|WiFi) act="android.settings.WIFI_SETTINGS" ;;
                bt|bluetooth|蓝牙) act="android.settings.BLUETOOTH_SETTINGS" ;;
                display|显示) act="android.settings.DISPLAY_SETTINGS" ;;
                sound|声音) act="android.settings.SOUND_SETTINGS" ;;
                battery|电池) act="android.settings.BATTERY_SAVER_SETTINGS" ;;
                apps|应用) act="android.settings.APPLICATION_SETTINGS" ;;
                accessibility|无障碍) act="android.settings.ACCESSIBILITY_SETTINGS" ;;
            esac
            am start --user 0 -a "${'$'}act" >/dev/null 2>&1
            move_pkg_to_split_if_needed "com.android.settings" >/dev/null 2>&1 || true
            echo "GOTO_SETTINGS: ${'$'}act"
            ;;
        call|电话)
            case "${'$'}val" in *[!0-9+*#]*|"") echo "GOTO_DIAL_INVALID" >&2; return 1 ;; esac
            am start --user 0 -a android.intent.action.DIAL -d "tel:${'$'}val" >/dev/null 2>&1
            echo "GOTO_DIAL: ${'$'}val"
            ;;
        sms|短信)
            local num="${'$'}1"
            case "${'$'}num" in *[!0-9+*#]*|"") echo "GOTO_SMS_INVALID" >&2; return 1 ;; esac
            shift 2 2>/dev/null || true
            am start --user 0 -a android.intent.action.SENDTO -d "smsto:${'$'}num" --es sms_body "${'$'}*" >/dev/null 2>&1
            echo "GOTO_SMS: ${'$'}num"
            ;;
        *)
            echo "Usage: phone-ctl goto {url|alarm|settings|call|sms}" >&2
            return 1
            ;;
    esac
    sleep 0.10
    quick_ui_summary
}

cmd_look() {
    local q="${'$'}*"
    if [ -z "${'$'}q" ]; then q="简要描述当前画面核心内容和主要可点击按钮位置"; fi
    bridge_call GET "/overlay/hide" "" >/dev/null 2>&1
    sleep 0.08
    rm -f "${'$'}TMP/screen_look.png"
    screencap -p "${'$'}TMP/screen_look.png" 2>/dev/null
    chmod 644 "${'$'}TMP/screen_look.png" 2>/dev/null
    bridge_call GET "/overlay/show" "" >/dev/null 2>&1
    dump_hybrid_ui "${'$'}TMP/screen_look.png" >/dev/null 2>&1
    local meta img_path
    meta=${'$'}(bridge_call GET "/compress_screen?som=1&src=${'$'}TMP/screen_look.png" "" 2>/dev/null)
    rm -f "${'$'}TMP/screen_look.png"
    img_path=${'$'}(printf '%s' "${'$'}meta" | sed -n 's/.*PATH=\([^ ]*\).*/\1/p')
    if [ -z "${'$'}img_path" ] || [ ! -f "${'$'}img_path" ]; then
        echo "LOOK_ERROR: screenshot failed" >&2
        return 1
    fi
    local fmodel="${'$'}{AGY_LOOK_MODEL:-gemini-3.8-flash-low}"
    export HOME="${'$'}AGY_HOME"
    echo "=== FLASH_VISION (${'$'}fmodel | ${'$'}meta) ==="
    local out
    shq() {
        printf "'%s'" "${'$'}(printf '%s' "${'$'}1" | sed "s/'/'\\\\''/g")"
    }
    local prompt
    prompt="只用 read_file 读取图片 ${'$'}img_path，回答手机控屏问题：「${'$'}q」。请严格用1-3行简体中文回答，若找点击位置请按图上红色[编号]或青色物理像素标尺直接给出最精准物理坐标(x,y)或[编号]，不要废话。"
    out=${'$'}(eval "$(shq "${'$'}NATIVE_AGY") --model $(shq "${'$'}fmodel") --disable-slash-commands --output-format text -p $(shq "${'$'}prompt")" 2>/dev/null)
    if [ -n "${'$'}out" ]; then
        printf '%s\n' "${'$'}out"
    else
        echo "LOOK_EMPTY: 请直接用 read_file 查看 ${'$'}img_path 确认画面"
    fi
}

cmd_open() {
    local prev
    prev=${'$'}(bridge_call GET "/ui_sig" "" 2>/dev/null)
    cmd_app "${'$'}1" || return 1
    wait_ui_change "${'$'}prev" 1200
    cmd_screen
}

cmd_apps() {
    pm list packages -3 2>/dev/null | sed 's/package://g' | grep -viE "bank|alipay|unionpay|dcep|spay|wallet|ebank|icbc|abchina|cmb|boc|psbc|citic|pingan|paypal" | sort
}

cmd_ask() {
    local msg="${'$'}*"
    RES=${'$'}(bridge_call POST "/confirm" "${'$'}msg" 2>/dev/null)
    echo "${'$'}{RES:-DENIED}"
}

cmd_sms() {
    local n="${'$'}{1:-10}"
    content query --uri content://sms/inbox --projection address:body:date --sort "date DESC" 2>/dev/null | head -n "${'$'}n"
}

cmd_calendar() {
    local n="${'$'}{1:-10}"
    content query --uri content://com.android.calendar/events --projection title:dtstart:eventLocation 2>/dev/null | tail -n "${'$'}n"
}

cmd_notify() {
    local n="${'$'}{1:-20}"
    dumpsys notification --noredact 2>/dev/null | grep -E "android\.title=|android\.text=" | head -n "${'$'}n"
}

cmd_clipboard() {
    cmd clipboard get-text 2>/dev/null || service call clipboard 2 i32 1 2>/dev/null
}

case "${'$'}1" in
    info) cmd_info ;;
    screen) cmd_screen ;;
    open) cmd_open "${'$'}2" ;;
    flow|batch|do) shift; cmd_flow "${'$'}@" ;;
    find-click) shift; cmd_find_click "${'$'}@" ;;
    send-any) shift; cmd_send_any "${'$'}@" ;;
    goto) shift; cmd_goto "${'$'}@" ;;
    look) shift; cmd_look "${'$'}@" ;;
    click) cmd_click "${'$'}2" ;;
    type) shift; cmd_type "${'$'}@" ;;
    send) shift; cmd_send "${'$'}@" ;;
    tap) cmd_tap "${'$'}2" "${'$'}3" ;;
    longpress) cmd_longpress "${'$'}2" "${'$'}3" "${'$'}4" ;;
    swipe) cmd_swipe "${'$'}2" "${'$'}3" "${'$'}4" "${'$'}5" "${'$'}6" ;;
    text) shift; cmd_text "${'$'}@" ;;
    key) cmd_key "${'$'}2" ;;
    app) cmd_app "${'$'}2" ;;
    apps) cmd_apps ;;
    ask) shift; cmd_ask "${'$'}@" ;;
    sms) cmd_sms "${'$'}2" ;;
    calendar) cmd_calendar "${'$'}2" ;;
    notify) cmd_notify "${'$'}2" ;;
    clipboard) cmd_clipboard ;;
    vdisplay) cmd_vdisplay "${'$'}2" ;;
    wait) sleep "${'$'}{2:-1}"; echo "WAITED ${'$'}{2:-1}s" ;;
    *)
        echo "Usage: phone-ctl {flow|goto|find-click|send-any|look|open|screen|click|send|type|tap|swipe|key|vdisplay|ask|info|apps|sms|calendar|notify|clipboard}"
        exit 1
        ;;
esac
""".trimIndent() + "\n"
}
