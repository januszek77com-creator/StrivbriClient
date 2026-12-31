# Boty AFK (serwer do panelu "E" w Strivbri Client)

Maks. 20 botów, każdy na własnym koncie Microsoft. Używaj tam, gdzie regulamin serwera pozwala na boty.

Termux (z F-Droid):

    pkg install proot-distro
    proot-distro install ubuntu
    proot-distro login ubuntu

W Ubuntu:

    apt update && apt install -y git nodejs npm cmake g++ make
    git clone -b boty-afk https://github.com/januszek77com-creator/StrivbriClient
    cd StrivbriClient/bots && npm install && npm start

Zostaw Termux włączony, uruchom Strivbri Client i kliknij E.
Folder `konta/` zawiera tokeny logowania. Nikomu go nie wysyłaj.
