# BNB Arène

Simulateur de trading façon jeu, branché sur le **vrai prix du BNB** (Binance, en direct), avec de l'argent fictif.

- Parties de 1 h, 4 h ou 24 h, capital de 100 $, 1 000 $ ou 10 000 $.
- Ordres au marché, limite et stop-loss, avec frais réels (0,1 %) et glissement.
- Les ordres s'exécutent même appli fermée : au retour, l'appli rejoue les bougies d'une minute manquées.
- Fin de partie : ton résultat face à « acheter et garder », badges, historique.
- **Labo** : les stratégies classiques réglées sur le passé, jugées sur l'inconnu et confrontées au hasard.
- **Atelier** (1.2) : construis ta propre règle (tendance, croisement, momentum, RSI, calme, stop suiveur, taille selon l'agitation) et passe-la aux six épreuves : hors échantillon, hasard, autres cryptos (BTC, ETH, SOL, XRP), réglages voisins, frais doublés, année par année. Score de robustesse sur 100, puis ta règle peut jouer en direct contre les robots dans tes parties. En plus : la même règle sur un portefeuille de 5 cryptos à parts égales, un réglage glissant (recalé chaque mois sur l'année écoulée), et des notifications quand ta règle change d'avis sur le vrai prix, appli fermée.

Données publiques Binance, aucune clé ni compte. Tout reste sur le téléphone.

## Compiler

Chaque push sur `main` compile l'APK (onglet Actions › artefact `BnbArene-apk`).
Pour une version : Releases › Draft a new release › tag `vX.Y.Z`, l'APK est joint automatiquement.

Signature : mêmes secrets que Muzik Universe (`MUZIK_KEYSTORE_B64`, `MUZIK_KEYSTORE_PASSWORD`, `MUZIK_KEY_ALIAS`, `MUZIK_KEY_PASSWORD`).
