# AGENTS.md — wsw-olomouc

Tento soubor je vstupní brána pro agenty. Projekt: wsw-olomouc.

<!-- OPENCODE-RULES v1 — managed block; do not edit by hand -->
## Pravidla pro práci v OpenCode (v1)

1. Žádná práce bez schváleného BRIEFu (goal, scope, allowed, acceptance, stop, budget, ledger).
2. Jeden úkol = jedna session. Pokračuj v ní, nezačínej znovu.
3. Reviewer subagent na každou změnu, která má být commitnuta; max 2 kola, žádné třetí.
4. Report bez verdiktu není hotový. UNREVIEWED není hotovo.
5. Merge, push, deploy, delete, credentials a systémové změny: jen operátorovo GO, nikdy unattended.
6. Nikdy nevypisuj ani nekopíruj secrets; hodnoty ve výstupu rediguj.
7. Rozpočet: 3,00 USD/den na účet; při 2,40 USD přepni na levnou routu.
8. Souběžnost: 1 hlavní session + max 1 subagent, dokud běží Agora.
9. Po 504 nebo ztracené session nejdřív zkontroluj stav, pak opakuj; timeout není důkaz zastavení.
10. Zapiš pokusy, routu a verdikt do ledger řádku briefu.
11. `finish_reason=length` nebo prázdný výstup je selhání, ne hotovo.
12. Modely: DeepSeek V4.1 Flash je základ, GLM 5.3 Flash fallback, GLM 5.4 heavy/reviewer, Kimi escalation. Reasoning `high`, nikdy `max`.
<!-- /OPENCODE-RULES -->
