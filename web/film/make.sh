#!/usr/bin/env bash
# 장면 네 개(1.mp4~4.mp4)와 앱 화면으로 소개 영상을 만든다. ffmpeg와 Playwright가 필요하다.
# 헤드셋은 휴대폰에서 글에 가리지 않도록 세로로 따로 찍은 3-tall.mp4를 함께 쓴다.
#   bash web/film/make.sh <장면 폴더> <앱 화면 폴더>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; scenes="$1"; shots="$2"; out="$here/../site"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
node "$here/phone.cjs" "$shots" "$tmp"

# 장면은 0.8초씩 겹친다. 마지막 장면이 첫 장면으로 이어져 되풀이할 때 끊기지 않는다.
film() { # 이름, 장면 1~2 맞춤, 장면 4 맞춤, 휴대폰 x, 휴대폰 y, 화질, 장면 3 파일, 장면 3 맞춤
  local ease="pow(1-min(max((t-0.9)/1.5,0),1),4)"
  ffmpeg -v error -y -i "$scenes/1.mp4" -i "$scenes/2.mp4" -i "$scenes/$7" -i "$scenes/4.mp4" \
    -loop 1 -framerate 25 -t 7.8 -i "$tmp/$1-1-today.png" -loop 1 -framerate 25 -t 7.8 -i "$tmp/$1-4-ask.png" -filter_complex "
    [0:v]fps=25,$2,split[a][z]; [a]trim=0.8:5.2,setpts=PTS-STARTPTS[s1]; [z]trim=0:0.8,setpts=PTS-STARTPTS[s5];
    [1:v]fps=25,$2,trim=0:5.2,setpts=PTS-STARTPTS[s2]; [2:v]fps=25,$8,trim=0:5.2,setpts=PTS-STARTPTS[s3];
    [3:v]setpts=1.5*(PTS-STARTPTS),fps=25,$3,trim=0:7.8,setpts=PTS-STARTPTS[wall];
    [4:v]format=rgba,fade=in:st=0.9:d=0.9:alpha=1[p1]; [5:v]format=rgba,fade=in:st=4.3:d=0.7:alpha=1[p2];
    [wall][p1]overlay=x=$4:y='$5+90*$ease'[w1]; [w1][p2]overlay=x=$4:y=$5,format=yuv420p,settb=AVTB,setsar=1[s4];
    [s1][s2]xfade=duration=0.8:offset=3.6[x1]; [x1][s3]xfade=duration=0.8:offset=8.0[x2];
    [x2][s4]xfade=duration=0.8:offset=12.4[x3]; [x3][s5]xfade=duration=0.8:offset=19.4,hqdn3d=1.5:1.5:4:4,format=yuv420p[v]" \
    -map "[v]" -an -c:v libx264 -preset slow -crf "$6" -movflags +faststart "$out/film-$1.mp4"
  ffmpeg -v error -y -i "$out/film-$1.mp4" -frames:v 1 -c:v libwebp -quality 78 "$out/film-$1.webp"
}
film wide "scale=1920:1080,settb=AVTB,setsar=1" "scale=1920:1080" 926 -20 26 3.mp4 "scale=1920:1080,settb=AVTB,setsar=1" &
film tall "crop=608:1080:656:0,scale=720:1280,settb=AVTB,setsar=1" "crop=608:1080:1090:0,scale=720:1280" -20 -60 26 3-tall.mp4 "scale=720:1280,settb=AVTB,setsar=1" &
wait
