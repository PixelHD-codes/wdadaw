# PixBot — PvP NPC Server Mod (Minecraft 26.2 & 26.3 Fabric)

Server-seitige Fabric-Mod (funktioniert auf dedizierten Fabric-Servern **und** im Einzelspieler / LAN-Welt), die echte `ServerPlayer`-PvP-Bots (`bot001`, `bot002`, ...) mit Full-Self-Fighting-AI spawnt.

## Befehle
- `/add bot 001` — Spawnt `bot001` vor dir und kopiert automatisch deine Ruestung, Offhand & Hotbar (falls leer -> `basic`-Kit).
- `/delete` / `/delete 001` / `/delete all` — Loescht deine(n) Bot(s).
- `/px bot easy|normal|hard|good` (optional + `bot001`) — Stellt die PvP-Staerke ein (`good` = voller Profi Self-Fight Modus).
- `/px bot give lood basic|good|op|copy` (auch `loot` moeglich) — Vergibt fertige PvP-Kits oder kopiert erneut vom Ersteller.
- `/px bot fight on|off` — Pausiert oder startet den Kampf.
- `/px bot target <all|Spielername>` — Bestimmt, wen der Bot angreift.
- `/px bot list` / `/px bot tp` / `/px bot skin <Spielername|reset>` — Uebersicht, Teleport & Skin-Steuerung.

## Pix Client /hunt Kompatibilitaet
Da jeder Bot ein echter `ServerPlayer` mit dem Namen `bot001` ist, erkennt dein Pix Client / PixHack ihn ohne Umwege per `/hunt on bot001`, `/team hunt on bot001`, KillAura und 48m Radar.
