@echo off
rem Turns the relay for calls on: Cloudflare Realtime TURN, 1,000 GB a month free. See docs/CALLING.md.
rem Opens the browser once to log in; the key goes straight to the Worker and is never shown or saved.
cd /d "%~dp0"
node together\relay.mjs
pause
