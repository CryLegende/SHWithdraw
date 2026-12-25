<div align="center">

<img src="assets/logo.png" alt="SkyHand" width="140">

# SHWithdraw

*Chèques de SHCoins et bouteilles d'EXP, encaissables par clic droit, et le menu de l'EXP du joueur (/exp).*

<img src="https://img.shields.io/badge/Paper-26.4-f2a900?style=for-the-badge" alt="Paper 26.4"> <img src="https://img.shields.io/badge/Java-25-e76f00?style=for-the-badge" alt="Java 25"> <img src="https://img.shields.io/badge/SkyHand-Opale-3aa655?style=for-the-badge" alt="SkyHand Opale">

</div>

---

## Présentation

Chèques de SHCoins et bouteilles d'EXP, encaissables par clic droit. `/cheque` transforme des SHCoins en chèque, `/xpbottle` met de l'EXP en bouteille.

Accroupi, un clic droit encaisse toute la pile tenue d'un coup, avec un seul message et le total. Les objets sortent de la main, relue à cet instant, avant que l'argent ou l'EXP soit donné ; si l'économie refuse, ils reviennent.

`/cheque` sans montant ouvre la fenêtre « Faire un chèque » : le montant (`50000`, `50k`, `1,5M`), le nombre, et un bouton pour chacun des derniers montants choisis par le joueur (`cheque.montants-recents`), gardés avec ses données. Un client trop ancien pour les dialogues reçoit le rappel de la commande.

`/exp` (et `/xp`) ouvre le menu de l'EXP du joueur, décrit dans `menus.yml` : son niveau et son EXP, la mise en bouteille par un dialogue (la bouteille contient exactement l'EXP demandée, les frais sont pris en plus : 1 000 EXP en bouteille coûtent 1 010 EXP à 1 %), toutes ses bouteilles bues d'un coup, et des boutons vers l'enchanteur, le tinkerer, l'hôtel des ventes, l'exp de network et une page « Gagner de l'EXP ». Avec des arguments (`give`, `set`, `take`, `show`, `reset`), `/exp` reste la commande d'EssentialsX ; après un `give`, chaque joueur qui a reçu de l'EXP voit la ligne `+X EXP (/exp)` : les récompenses qui donnent de l'EXP par `exp give` n'écrivent donc pas leur propre ligne.

Un clic droit sur un coffre, un coffre piégé, un tonneau, un coffre de l'End, une boîte de Shulker, un entonnoir, un four… est pour le bloc, comme avec tout objet en main : le chèque ou la bouteille reste dans la main. Accroupi, la pile est encaissée. Rien ne change sur les autres blocs et en l'air.

Les objets portent les clés NBT `bCashNote` et `bWithdrawXp` : les chèques et bouteilles déjà en circulation restent encaissables.

Un chèque ou une bouteille d'un autre format (Solidité cachée, modèle d'objet, présentation différente) est remplacé par l'objet actuel, avec la même valeur stockée, le même signataire, la même quantité et la même case : à la connexion (inventaire et coffre de l'End), à l'ouverture d'un conteneur ou du coffre de l'End, au ramassage, à la fermeture d'un inventaire et lors d'un tour régulier des joueurs en ligne. La valeur n'est jamais recalculée : l'encaissement donne exactement ce qu'il donnait, et les deux formats ne restent pas côte à côte sans s'empiler.

Les créations, encaissements et dons sont écrits dans SHLogs (`plugins/SHLogs/SHWithdraw/`) : le fichier `cheques` pour les chèques et `bouteilles-exp` pour les bouteilles.

Utilisé sur : **Opale**.

Dans `/exp`, « Boire mes bouteilles » se voile de blanc quand le joueur n'a aucune bouteille. `voile-sans: <condition>` de `menus.yml` fait pareil sur n'importe quel objet du menu, avec les conditions de `[si:…]`.

## Dépendances

- Obligatoires : `Vault`, `NBTAPI`
- Optionnelles : `Essentials` (`/exp give|set|take|show|reset`), `SHLogs`, `PlaceholderAPI` (placeholders dans `menus.yml`), `ViaVersion` (version du client pour les dialogues)

## Commandes

| Commande | Alias | Description | Permission |
|---|---|---|---|
| `/exp` | `/xp` | Menu de l'EXP du joueur. `/exp bouteille` : dialogue de mise en bouteille. Avec d'autres arguments : la commande `/exp` d'EssentialsX. | `shwithdraw.menu` |
| `/cheque` | — | Fenêtre « Faire un chèque ». | `shwithdraw.cheque.withdraw` |
| `/cheque <montant\|all> [nombre]` | — | Transforme des SHCoins en chèque. | `shwithdraw.cheque.withdraw` (`all` : `shwithdraw.cheque.withdraw.all`) |
| `/xpbottle <xp\|all\|<niveaux>l> [nombre]` | — | Met de l'EXP en bouteille. | `shwithdraw.xpbottle.withdraw` (`all` : `shwithdraw.xpbottle.withdraw.all`) |
| `/shwithdraw givecashnote <joueur> <montant> [nombre] [signataire]` | `/shwithdraw givenote` | Donne des chèques à un joueur. | `shwithdraw.admin.givecashnote` |
| `/shwithdraw givecashnoteall <montant> [nombre] [signataire]` | — | Donne des chèques à tous les joueurs en ligne. | `shwithdraw.admin.givecashnoteall` |
| `/shwithdraw givexpbottle <joueur> <xp> [nombre] [enchanteur]` | `/shwithdraw givexpb` | Donne des bouteilles d'EXP à un joueur. | `shwithdraw.admin.givexpbottle` |
| `/shwithdraw givexpbottleall <xp> [nombre] [enchanteur]` | `/shwithdraw givexpball` | Donne des bouteilles d'EXP à tous les joueurs en ligne. | `shwithdraw.admin.givexpbottleall` |
| `/shwithdraw info` | — | Affiche le type et la valeur réellement stockée (celle qui sera encaissée) de l'objet tenu en main. | `shwithdraw.admin.info` |
| `/shwithdraw reload` | — | Recharge `config.yml`, `messages.yml` et `menus.yml`. Un fichier YAML invalide laisse l'ancienne configuration en place et affiche le fichier et la ligne de l'erreur. | `shwithdraw.admin.reload` |

Les sous-commandes de `/shwithdraw` marchent en console, sauf `info`. Un don fait 100 piles au plus par joueur, comme `/give`. L'encaissement se fait par clic droit sur l'objet (`shwithdraw.cheque.redeem`, `shwithdraw.xpbottle.redeem`).

## Permissions

| Permission | Description | Par défaut |
|---|---|---|
| `shwithdraw.menu` | Le menu de `/exp` (sans elle, `/exp` reste celle d'EssentialsX) | `true` |
| `shwithdraw.cheque.withdraw` | `/cheque` | `op` |
| `shwithdraw.cheque.withdraw.all` | `/cheque all` | `op` |
| `shwithdraw.cheque.redeem` | Encaisser un chèque | `op` |
| `shwithdraw.xpbottle.withdraw` | `/xpbottle` | `op` |
| `shwithdraw.xpbottle.withdraw.all` | `/xpbottle all` | `op` |
| `shwithdraw.xpbottle.redeem` | Boire une bouteille d'EXP | `op` |
| `shwithdraw.bypass` | Pas de minimum, de maximum ni de taxe sur `/cheque` et `/xpbottle` | `op` |
| `shwithdraw.admin` | Toutes les sous-commandes de `/shwithdraw` et `shwithdraw.bypass` | `op` |
| `shwithdraw.admin.givecashnote` | `/shwithdraw givecashnote`, donner un chèque à un joueur | `op` |
| `shwithdraw.admin.givecashnoteall` | `/shwithdraw givecashnoteall`, donner un chèque à tous les joueurs en ligne | `op` |
| `shwithdraw.admin.givexpbottle` | `/shwithdraw givexpbottle`, donner une bouteille d'EXP à un joueur | `op` |
| `shwithdraw.admin.givexpbottleall` | `/shwithdraw givexpbottleall`, donner une bouteille d'EXP à tous les joueurs en ligne | `op` |
| `shwithdraw.admin.info` | `/shwithdraw info`, valeur stockée dans le chèque ou la bouteille tenu en main | `op` |
| `shwithdraw.admin.reload` | `/shwithdraw reload`, recharger `config.yml`, `messages.yml` et `menus.yml` | `op` |

## Configuration

Fichiers par défaut, avec des valeurs d'exemple. Cliquez sur un fichier pour l'ouvrir :

<pre>
plugins/SHWithdraw/
├── <a href="src/main/resources/config.yml">config.yml</a>
├── <a href="src/main/resources/menus.yml">menus.yml</a>
└── <a href="src/main/resources/messages.yml">messages.yml</a>
</pre>

## Compilation

Java 25 et Maven :

```bash
mvn clean package
```

Le pom parent et les classes communes viennent de [SHSocle](https://github.com/CryLegende/SHSocle) : `mvn install` dans son dossier avant la première compilation.

Le jar est généré dans `target/`.

---

<div align="center">

<sub>Développé par <b>Cry_Legende</b> pour le serveur <b>SkyHand</b> · Tous droits réservés</sub>

</div>
