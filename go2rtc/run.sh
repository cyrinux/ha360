#!/usr/bin/env bash
# Entrypoint: write go2rtc.yaml from Home Assistant add-on options
# (/data/options.json) or, standalone, from environment variables.
set -euo pipefail

opts=/data/options.json
opt() { # opt <key> <env-var> <default>
  local v=""
  if [[ -f $opts ]]; then v=$(jq -r --arg k "$1" '.[$k] // empty' "$opts"); fi
  echo "${v:-${!2:-$3}}"
}

res=$(opt resolution HA360_RESOLUTION 1920)
flat=$(opt flat_view HA360_FLAT_VIEW true)
yaw=$(opt flat_yaw HA360_FLAT_YAW 0)
user=$(opt rtsp_username HA360_RTSP_USERNAME "")
pass=$(opt rtsp_password HA360_RTSP_PASSWORD "")
log=$(opt log_level HA360_LOG_LEVEL info)
ui=$(opt expose_web_ui HA360_EXPOSE_WEB_UI false)

case $res in 1280|1920|3840) ;; *) echo "invalid resolution: $res" >&2; exit 1 ;; esac
[[ $yaw =~ ^-?[0-9]+$ ]] && (( yaw >= -180 && yaw <= 180 )) || { echo "invalid flat_yaw: $yaw" >&2; exit 1; }
case $flat in true|false) ;; *) echo "invalid flat_view: $flat" >&2; exit 1 ;; esac
case $ui in true|false) ;; *) echo "invalid expose_web_ui: $ui" >&2; exit 1 ;; esac
case $log in trace|debug|info|warn|error) ;; *) echo "invalid log_level: $log" >&2; exit 1 ;; esac
if [[ -n $user && -z $pass ]] || [[ -z $user && -n $pass ]]; then
  echo "set both rtsp_username and rtsp_password, or neither" >&2; exit 1
fi

conf=${HA360_CONFIG:-/tmp/go2rtc.yaml}
{
  echo "log:"
  echo "  level: $log"
  echo "api:"
  # The go2rtc UI/API can add streams, so it stays local unless asked.
  if [[ $ui == true ]]; then echo "  listen: \":1984\""; else echo "  listen: \"127.0.0.1:1984\""; fi
  echo "rtsp:"
  echo "  listen: \":8554\""
  if [[ -n $user ]]; then
    echo "  username: $(jq -Rn --arg v "$user" '$v')"
    echo "  password: $(jq -Rn --arg v "$pass" '$v')"
  fi
  echo "streams:"
  # Equirectangular 2:1 H.264 straight from the camera, no transcoding.
  echo "  ha360: exec:python3 /opt/ha360/hacam.py stream -r $res#killsignal=15#killtimeout=5"
  if [[ $flat == true ]]; then
    # Rectilinear front view for dashboards; transcodes only while watched.
    echo "  ha360_flat: ffmpeg:ha360#video=h264#raw=-vf v360=input=e:output=flat:h_fov=110:v_fov=62:w=1280:h=720:yaw=$yaw"
  fi
} > "$conf"

echo "HA360: ${res}px, flat view ${flat}, RTSP auth $([[ -n $user ]] && echo on || echo off)" >&2
exec go2rtc -config "$conf"
