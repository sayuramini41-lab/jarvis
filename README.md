# JARVIS (rules වලින් වැඩ කරන Android app එක)

AI model නෑ. Sinhala / English / Singlish keywords වලින් commands තේරුම් ගන්නවා.
Router.kt එකේ words list වලට අලුත් words එකතු කරලා JARVIS ට අලුත් දේවල් ඉගැන්නුවාට වැඩේ ඉවරයි.

## APK එක හදන විදිහ (PC ඕන නෑ)

1. github.com එකේ free account එකක් හදන්න, අලුත් repo එකක් හදන්න (නම: jarvis).
2. Termux වල:
   pkg install -y git unzip
   cd ~ && unzip JARVIS-APK-Project.zip -d jarvis-apk && cd jarvis-apk
   git init -b main
   git add .
   git commit -m "JARVIS"
   git remote add origin https://github.com/<username>/jarvis.git
   git push -u origin main
   (password එක ඉල්ලුවොත් GitHub Personal Access Token එකක් දෙන්න: Settings > Developer settings > Tokens, "repo" + "workflow" permission)
3. GitHub repo එකේ Actions tab එකට යන්න. "Build APK" run එක ඉවර වෙනකම් (3-6 මිනිත්තු) ඉන්න.
4. Run එක ඇතුළට ගිහින් පහළ "Artifacts" > jarvis-debug-apk download කරන්න. Zip එක unzip කරලා app-debug.apk install කරන්න.

## Build එක fail වුණොත්
Actions logs වල අන්තිම error lines ටික copy කරලා Claude ට දෙන්න.

## Voice
- කතා කරන්න: 🎤 බටන් එක. Google speech popup එකක් එනවා (Sinhala "සිං" / English "EN" toggle එක).
- JARVIS කතා කරන්න: Sinhala TTS voice data ඕන (🔊 බටන් එක > Install voice data > Sinhala).
