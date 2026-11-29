#!/usr/bin/env bash
set -e

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_DIR="$ROOT_DIR/backend"
WEB_DIR="$ROOT_DIR/quakemind-web"
LOG_DIR="$ROOT_DIR/.logs"
mkdir -p "$LOG_DIR"

BACKEND_HOST="${QUAKEMIND_HOST:-127.0.0.1}"
INTERNETSIZ=0
case "${1:-}" in
  --telefon) BACKEND_HOST="0.0.0.0" ;;
  # Internetsiz gosterim (J-193): laptop sunucu, telefonlar erisim noktasina
  # baglanir. Sunucu disari cikmaz, HTTPS ile 8443'te dinler ve konsolu da
  # kendisi verir. Ayrinti: DEMO_CALISTIRMA.md "Internetsiz gosterim".
  # --cevrimdisi eski adidir, ayni isi yapar.
  --internetsiz|--cevrimdisi) BACKEND_HOST="0.0.0.0"; INTERNETSIZ=1 ;;
  "") ;;
  *) echo "Kullanim: ./start.sh [--telefon | --internetsiz]" >&2; exit 2 ;;
esac

# Windows (Git Bash/MSYS) needs taskkill to kill the whole process tree,
# otherwise child processes (e.g. node spawned by npm) survive Ctrl+C.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) IS_WINDOWS=1 ;;
  *) IS_WINDOWS=0 ;;
esac

kill_tree() {
  local pid="$1"
  [ -z "$pid" ] && return 0
  if [ "$IS_WINDOWS" = "1" ]; then
    # $! is an MSYS-internal PID, not the real Windows PID taskkill needs.
    local winpid="$pid"
    if [ -r "/proc/$pid/winpid" ]; then
      winpid="$(cat "/proc/$pid/winpid" 2>/dev/null)"
    fi
    taskkill //PID "$winpid" //T //F >/dev/null 2>&1
  else
    kill "$pid" 2>/dev/null
  fi
}

get_lan_ip() {
  # Backend dinliyor 0.0.0.0:8000, yani telefonun gorebilecegi adres
  # 127.0.0.1 degil, bu makinenin LAN/hotspot IP'si. Gercek bir paket
  # gondermeden hangi arayuzun kullanilacagini ogrenmek icin soket
  # trigi kullaniyoruz -- ipconfig/ifconfig parse etmekten daha guvenilir.
  # Internetsiz erisim noktasinda varsayilan rota olmayabilir: 8.8.8.8
  # olmazsa ozel adreslerle denenir (UDP connect paket gondermez).
  if command -v python3 >/dev/null 2>&1; then
    python3 -c '
import socket
for hedef in ("8.8.8.8", "10.255.255.255", "192.168.255.255"):
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect((hedef, 80))
        ip = s.getsockname()[0]
        s.close()
        if not ip.startswith("127.") and ip != "0.0.0.0":
            print(ip)
            break
    except Exception:
        pass
' 2>/dev/null
  fi
}

CLEANED_UP=0
cleanup() {
  [ "$CLEANED_UP" = "1" ] && return 0
  CLEANED_UP=1
  echo ""
  echo "Sistem kapatiliyor..."
  kill_tree "$BACKEND_PID"
  kill_tree "$WEB_PID"
  wait 2>/dev/null
}
trap cleanup EXIT INT TERM

echo "==> Backend (FastAPI) baslatiliyor... (NLP/risk modelleri yuklenecek, bu 1-2 dakika surebilir, lutfen bekleyin)"
cd "$BACKEND_DIR"
if [ -x "./venv/Scripts/python.exe" ]; then
  PYTHON_BIN="./venv/Scripts/python.exe"
elif [ -x "./venv/bin/python" ]; then
  PYTHON_BIN="./venv/bin/python"
elif [ -x "$ROOT_DIR/.venv/Scripts/python.exe" ]; then
  PYTHON_BIN="$ROOT_DIR/.venv/Scripts/python.exe"
elif [ -x "$ROOT_DIR/.venv/bin/python" ]; then
  PYTHON_BIN="$ROOT_DIR/.venv/bin/python"
else
  echo "HATA: Backend Python sanal ortami bulunamadi. Once kurulum yapin:"
  echo "  python -m venv .venv && .venv/Scripts/python -m pip install -r backend/requirements.txt"
  exit 1
fi
BACKEND_PORT="${QUAKEMIND_PORT:-8000}"
SEMA="http"
if [ "$INTERNETSIZ" = "1" ]; then
  if [ ! -f "$ROOT_DIR/konsol/dist/index.html" ]; then
    echo "HATA: konsol paketi yok. Internet varken bir kez:"
    echo "  cd konsol && npm ci && npm run build"
    exit 1
  fi
  BACKEND_PORT="${QUAKEMIND_PORT:-8443}"
  SEMA="https"
  # Sertifika yoksa ya da laptopun bugunku IP'si sertifikada yoksa sunucu
  # sertifikasi yeniden uretilir. CA korunur: telefonlar QR'i yeniden okutmaz.
  CD_IP="$(get_lan_ip)"
  # Yerel CA yalniz ozel IP'lere sertifika imzalar (yerel_tls.py, ad kisiti).
  if [ -n "$CD_IP" ] && ! "$PYTHON_BIN" -c "import sys, yerel_tls; sys.exit(0 if yerel_tls.yerel_ip_mi('$CD_IP') else 1)" 2>/dev/null; then
    echo "UYARI: Bulunan IP ($CD_IP) ozel ag adresi degil; sertifikaya eklenmedi."
    echo "       Erisim noktasini acip yeniden baslatin ya da: python araclar_yerel_sertifika.py --ip <erisim noktasi IP>"
    CD_IP=""
  fi
  if ! "$PYTHON_BIN" -c "
import sys, yerel_tls
d = yerel_tls.durum()
sys.exit(0 if d['hazir'] and ('$CD_IP' == '' or '$CD_IP' in d['adlar']) else 1)
" 2>/dev/null; then
    echo "==> Yerel HTTPS sertifikasi uretiliyor (IP: ${CD_IP:-yok})..."
    "$PYTHON_BIN" araclar_yerel_sertifika.py ${CD_IP:+--ip "$CD_IP"}
  fi
  echo "==> Internetsiz calisma hazirlik denetimi:"
  QUAKEMIND_INTERNETSIZ=1 "$PYTHON_BIN" araclar_internetsiz_hazirla.py || \
    echo "    (Eksik kalemler internetsiz calismaz; ayrinti yukarida.)"
  export QUAKEMIND_INTERNETSIZ=1 QUAKEMIND_TLS=1 QUAKEMIND_KONSOL=1 QUAKEMIND_CEREZ_GUVENLI=1
  export QUAKEMIND_PORT="$BACKEND_PORT"
  if [ -n "$CD_IP" ]; then export QUAKEMIND_YEREL_ADRES="https://$CD_IP:$BACKEND_PORT"; fi
fi
QUAKEMIND_HOST="$BACKEND_HOST" "$PYTHON_BIN" fastapi_app.py > "$LOG_DIR/backend.log" 2>&1 &
BACKEND_PID=$!

WEB_PID=""
WEB_STATUS="yuklenmedi (quakemind-web klasoru bu sparse checkout'ta yok)"
if [ "$INTERNETSIZ" = "1" ]; then
  WEB_STATUS="konsol sunucudan: https://localhost:$BACKEND_PORT"
elif [ -d "$WEB_DIR" ]; then
  echo "==> Frontend (Next.js) baslatiliyor..."
  cd "$WEB_DIR"
  export NVM_DIR="$HOME/.nvm"
  [ -s "$NVM_DIR/nvm.sh" ] && \. "$NVM_DIR/nvm.sh"
  if command -v nvm >/dev/null 2>&1; then
    nvm use 24.18.0 >/dev/null 2>&1 || true
  fi
  if [ ! -d "$WEB_DIR/node_modules" ]; then
    echo "==> node_modules bulunamadi, npm install calistiriliyor..."
    npm install
  fi
  npm run dev > "$LOG_DIR/web.log" 2>&1 &
  WEB_PID=$!
  WEB_STATUS="http://localhost:3000 (log: $LOG_DIR/web.log)"
fi

MOBILE_STATUS="Android projesi: cd mobile; ./gradlew :app:installDebug"

LAN_IP=""
if [ "$BACKEND_HOST" = "0.0.0.0" ]; then
  LAN_IP="$(get_lan_ip)"
fi

echo ""
echo "============================================================"
echo " Backend : $SEMA://127.0.0.1:$BACKEND_PORT   (log: $LOG_DIR/backend.log)"
echo " Frontend: $WEB_STATUS"
echo " Mobil   : $MOBILE_STATUS"
if [ "$INTERNETSIZ" = "1" ]; then
  echo " INTERNETSIZ KIP: sunucu disari cikmaz."
  if [ "${QUAKEMIND_UYDU_ISCISI:-0}" != "1" ]; then
    echo "   Uydu analizi iscisi kapali (bellek); tatbikat icin QUAKEMIND_UYDU_ISCISI=1 verin."
  fi
  echo "   Telefonlar: erisim noktasina baglanin, konsolda Profil > Telefon baglantisi"
  echo "   ekranindaki QR'i okutun${LAN_IP:+ (adres: https://$LAN_IP:$BACKEND_PORT)}."
elif [ "$BACKEND_HOST" != "0.0.0.0" ]; then
  echo " Fiziksel telefon icin: ./start.sh --telefon"
elif [ -n "$LAN_IP" ]; then
  echo " Mobil API IP: $LAN_IP:8000"
  echo "   (Android build backend URL ayarina"
  echo "    bu IP:port degerini yazin. Telefon ve bilgisayar ayni"
  echo "    ag/hotspot'ta olmali.)"
else
  echo " Mobil API IP: tespit edilemedi -- 'ipconfig' / 'ifconfig' ile"
  echo "   bu bilgisayarin LAN IP'sini bulup Android backend URL'sine yazin."
fi
echo " Durdurmak icin: Ctrl+C"
echo "============================================================"

wait
