@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"
title PharmacyOS Web Launcher

echo ==================================================
echo   PharmacyOS Web - Easy Launcher (Windows)
echo ==================================================
echo.

where node >nul 2>nul
if errorlevel 1 (
    echo [!] Node.js aapke PC par install nahi hai.
    echo     1. Browser me https://nodejs.org kholein
    echo     2. "LTS" button par click karke install karein
    echo     3. Install ke baad is file ko dubara double-click karein.
    echo.
    start https://nodejs.org
    pause
    exit /b 1
)

if not exist "web\node_modules" (
    echo [1/3] Web packages install ho rahe hain ^(sirf pehli baar^)...
    call npm --prefix web install
    if errorlevel 1 (
        echo [!] npm install fail ho gaya. Internet check karein.
        pause
        exit /b 1
    )
)

if not exist "web\.env" (
    echo.
    echo [2/3] Firebase Web App keys ek baar set karni hongi:
    echo     Firebase Console -^> pharmacyos-7955d -^> Project Settings -^> Your apps -^> Web ^(^</^>^)
    echo.
    set /p FB_API_KEY="1. Apna VITE_FIREBASE_API_KEY paste karein: "
    set /p FB_APP_ID="2. Apna VITE_FIREBASE_APP_ID paste karein: "

    if "!FB_API_KEY!"=="" (
        echo [!] API Key khali nahi ho sakti.
        pause
        exit /b 1
    )
    if "!FB_APP_ID!"=="" (
        echo [!] App ID khali nahi ho sakti.
        pause
        exit /b 1
    )

    (
        echo VITE_FIREBASE_API_KEY=!FB_API_KEY!
        echo VITE_FIREBASE_AUTH_DOMAIN=pharmacyos-7955d.firebaseapp.com
        echo VITE_FIREBASE_PROJECT_ID=pharmacyos-7955d
        echo VITE_FIREBASE_STORAGE_BUCKET=pharmacyos-7955d.firebasestorage.app
        echo VITE_FIREBASE_MESSAGING_SENDER_ID=905709651658
        echo VITE_FIREBASE_APP_ID=!FB_APP_ID!
        echo VITE_FIREBASE_DATABASE_ID=ai-studio-android-pharmacy-6ec00167-252e-4594-9ae5-6311726a623c
    ) > "web\.env"
    echo [OK] web\.env file ban gayi!
)

echo.
echo [3/3] Kya karna chahte hain?
echo   1 = Apne PC ke browser me chalayein (Local Test)
echo   2 = Internet par Live Website publish karein (Firebase Hosting)
echo.
set /p CHOICE="Number dabakar Enter karein (1 ya 2): "

if "%CHOICE%"=="1" (
    echo.
    echo Browser open ho raha hai: http://localhost:5173
    start "" "http://localhost:5173"
    call npm --prefix web run dev
    goto :end
)

if "%CHOICE%"=="2" (
    where firebase >nul 2>nul
    if errorlevel 1 (
        echo Firebase CLI install ho raha hai ^(sirf pehli baar^)...
        call npm install -g firebase-tools
    )
    echo.
    echo Agar pehli baar kar rahe hain to Google login window khulegi...
    call firebase login
    echo.
    echo Web app build ho raha hai...
    call npm --prefix web run build
    if errorlevel 1 (
        echo [!] Build fail ho gaya.
        pause
        exit /b 1
    )
    echo.
    echo Firebase Hosting par upload ho raha hai...
    call firebase deploy --only hosting
    echo.
    echo Ho gaya! Aapka live link: https://pharmacyos-7955d.web.app
    echo Note: Firebase Console -^> Authentication -^> Authorized domains me pharmacyos-7955d.web.app check karein.
    pause
    goto :end
)

echo Galat choice! Dobara chalakar 1 ya 2 chunein.
pause

:end
