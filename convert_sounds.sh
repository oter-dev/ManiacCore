#!/usr/bin/env bash

SRC_DIR="/home/oter/Загрузки"
DST_DIR="/home/oter/Проекты/Maniac/ManiacCore/src/gameplay/resources/assets/maniacgameplay/sounds"

mkdir -p "$DST_DIR"

echo "Конвертация и перенос звуков..."

convert_file() {
    local pattern="$1"
    local output_name="$2"
    local match=$(find "$SRC_DIR" -maxdepth 1 -type f -name "ElevenLabs_audio_*${pattern}*.mp3" | head -n 1)
    
    if [ -n "$match" ] && [ -f "$match" ]; then
        echo "Конвертация: $output_name <- $(basename "$match")"
        ffmpeg -y -i "$match" -vn -acodec libvorbis -ac 1 -ar 44100 "$DST_DIR/$output_name.ogg" 2>/dev/null
    else
        echo "[!] Файл с паттерном '$pattern' не найден в $SRC_DIR"
    fi
}

convert_file "Single quick, q" "lean_rustle"
convert_file "Running shoes s" "stumble"
convert_file "Heavy industria" "power_off"
convert_file "Low, quiet, con" "flashlight_hum"
convert_file "Single crisp, s" "flashlight_click"
convert_file "Loud thin metal" "vent_enter"
convert_file "Brutal heavy bl" "door_bash"
convert_file "Muffled, heavy" "door_locked_rattle"
convert_file "Metal lockpicks" "door_unlock"
convert_file "Heavy metallic" "door_lock"
convert_file "Soft magical gl" "blix_absorb"
convert_file "Short dry rustl" "pickup_item"
convert_file "Short, sharp, e" "vent_crawl"

echo "Создание sounds.json..."
cat << 'JSONEOF' > "$DST_DIR/../sounds.json"
{
  "vent_enter": {
    "sounds": ["maniacgameplay:vent_enter"]
  },
  "vent_exit": {
    "sounds": ["maniacgameplay:vent_exit"]
  },
  "vent_crawl": {
    "sounds": ["maniacgameplay:vent_crawl"]
  },
  "pickup_item": {
    "sounds": ["maniacgameplay:pickup_item"]
  },
  "blix_absorb": {
    "sounds": ["maniacgameplay:blix_absorb"]
  },
  "door_lock": {
    "sounds": ["maniacgameplay:door_lock"]
  },
  "door_unlock": {
    "sounds": ["maniacgameplay:door_unlock"]
  },
  "door_locked_rattle": {
    "sounds": ["maniacgameplay:door_locked_rattle"]
  },
  "door_bash": {
    "sounds": ["maniacgameplay:door_bash"]
  },
  "lockpick_fail": {
    "sounds": ["maniacgameplay:lockpick_fail"]
  },
  "flashlight_click": {
    "sounds": ["maniacgameplay:flashlight_click"]
  },
  "flashlight_hum": {
    "sounds": ["maniacgameplay:flashlight_hum"]
  },
  "power_off": {
    "sounds": ["maniacgameplay:power_off"]
  },
  "stumble": {
    "sounds": ["maniacgameplay:stumble"]
  },
  "lean_rustle": {
    "sounds": ["maniacgameplay:lean_rustle"]
  }
}
JSONEOF

echo "Готово! Все файлы обработаны."
