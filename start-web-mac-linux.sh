#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"

echo "=================================================="
echo "  PharmacyOS Web - Easy Launcher (Mac / Linux)"
echo "=================================================="
echo ""

if ! command -v node >/dev/null 2>&1; then
  echo "[!] Node.js install nahi hai. https://nodejs.org se LTS install karein."
  exit 1
fi

if [ ! -d "web/node_modules" ]; then
  echo "[1/3] Web packages install ho rahe hain (sirf pehli baar)..."
  npm --prefix web install
fi

if [ ! -f "web/.env" ]; then
  echo ""
  echo "[2/3] Firebase Console -> pharmacyos-7955d -> Project Settings -> Your apps -> Web (</>) se values paste karein:"
  read -r -p "1. VITE_FIREBASE_API_KEY: " FB_API_KEY
  read -r -p "2. VITE_FIREBASE_APP_ID: " FB_APP_ID

  if [ -z "$FB_API_KEY" ] || [ -z "$FB_APP_ID" ]; then
    echo "[!] API Key aur App ID dono zaroori hain."
    exit 1
  fi

  cat > web/.env <<EOF
VITE_FIREBASE_API_KEY=${FB_API_KEY}
VITE_FIREBASE_AUTH_DOMAIN=pharmacyos-7955d.firebaseapp.com
VITE_FIREBASE_PROJECT_ID=pharmacyos-7955d
VITE_FIREBASE_STORAGE_BUCKET=pharmacyos-7955d.firebasestorage.app
VITE_FIREBASE_MESSAGING_SENDER_ID=905709651658
VITE_FIREBASE_APP_ID=${FB_APP_ID}
VITE_FIREBASE_DATABASE_ID=ai-studio-android-pharmacy-6ec00167-252e-4594-9ae5-6311726a623c
EOF
  echo "[OK] web/.env file ban gayi!"
fi

echo ""
echo "[3/3] Option chunein:"
echo "  1 = Apne browser me chalayein (Local Test)"
echo "  2 = Internet par Live Website publish karein (Firebase Hosting)"
read -r -p "Enter 1 ya 2: " CHOICE

if [ "$CHOICE" = "1" ]; then
  npm --prefix web run dev
elif [ "$CHOICE" = "2" ]; then
  if ! command -v firebase >/dev/null 2>&1; then
    npm install -g firebase-tools
  fi
  firebase login
  npm --prefix web run build
  firebase deploy --only hosting
  echo "Live URL: https://pharmacyos-7955d.web.app"
else
  echo "Galat choice. 1 ya 2 enter karein."
  exit 1
fi
