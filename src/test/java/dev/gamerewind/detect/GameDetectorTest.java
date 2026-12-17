package dev.gamerewind.detect;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The shipped rules against the chat of real Minemen recordings (devtools/ChatScan) and Hypixel locations. */
class GameDetectorTest {
    static final class Events implements GameDetector.Listener {
        final List<String> log = new ArrayList<>();
        GameInfo started, ended;

        @Override
        public void gameStarted(GameInfo info, String cause) {
            started = info;
            log.add("start");
        }

        @Override
        public void gameEnded(GameInfo info, String reason) {
            ended = info;
            log.add("end: " + reason);
        }

        @Override
        public void gameCancelled(GameInfo info, String reason) {
            ended = info;
            log.add("never began: " + reason);
        }

        @Override
        public void marker(String type, String label) {
            log.add(type);
        }
    }

    static GameDetector minemen(Events ev) {
        RuleSet rules = RuleSet.defaults();
        assertEquals(List.of(), rules.problems());
        ServerRules mm = rules.forAddress("eu.minemen.club:25565");
        assertNotNull(mm);
        assertEquals("Minemen Club", mm.name());
        return new GameDetector(mm.forPlayer("EnderLumi"), GameDetector.Fallback.NONE, ev, null);
    }

    @Test
    void addressesFindTheirRules() {
        RuleSet rules = RuleSet.defaults();
        assertEquals("Minemen Club", rules.forAddress("minemen.club").name());
        assertEquals("Minemen Club", rules.forAddress("eu.mineman.club").name()); // the client's server list entry
        assertEquals("Hypixel", rules.forAddress("mc.HYPIXEL.net").name());
        assertEquals("Hypixel", rules.forAddress("hypixel.net.").name());
        assertNull(rules.forAddress("notminemen.club"));
        assertNull(rules.forAddress("play.example.org"));
    }

    @Test
    void aMinemenDuelFromItsRealChat() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("§6EU Classic Practice\n §71v1s, Parties, Events", false, 1_000);
        d.chat("       \n§eFireball Fight        \n §7▪ Ping Range: Off       \n   Searching for match...       \n       ", false, 12_000);
        assertEquals(GameDetector.State.IDLE, d.state());
        d.chat("\n§6Unranked Match\n §7▪ Map: §fTropic\n ▪ Opponent: PlayerA (Silver IV)\n ▪ Ping: 45 ms\n ", false, 14_840);
        assertEquals(GameDetector.State.IN_GAME, d.state());
        GameInfo g = d.game();
        assertEquals("Fireball Fight", g.get("kit"));
        assertEquals("Tropic", g.get("map"));
        assertEquals("PlayerA", g.get("opponent"));
        assertEquals("Fireball Fight (Unranked Match) · Map Tropic · vs PlayerA", g.summary("Map", "vs"));
        d.title("5", false, 14_850);
        d.chat("Match started!", false, 19_850);
        d.chat("SealPvP BLACKJACK: Match Results lol", false, 20_000); // someone in the chat
        assertEquals(GameDetector.State.IN_GAME, d.state());
        d.chat("PlayerA was killed by EnderLumi!", false, 35_380);
        d.chat("KILL! PlayerA", true, 35_380);
        d.chat("EnderLumi was killed by PlayerA!", false, 49_340);
        d.chat("       \nBED DESTRUCTION ▪ Blue Bed was destroyed by EnderLumi!\n       ", false, 91_230);
        d.chat("EnderLumi fell into the void!", false, 92_780);
        d.chat("PlayerA was hit into the void by EnderLumi! FINAL KILL", false, 103_390);
        d.chat("Match Results (Click to view)", false, 103_390);
        d.title("VICTORY!", false, 103_390);
        assertEquals(GameDetector.State.ENDING, d.state());
        d.tick(106_389);
        assertEquals(GameDetector.State.ENDING, d.state());
        d.tick(106_390);
        assertEquals(GameDetector.State.IDLE, d.state());
        assertEquals(List.of("start", "GAME_START", "KILL", "DEATH", "OBJECTIVE", "DEATH", "KILL",
            "end: chat \"Match Results (Click to view)\""), ev.log);
        assertSame(g, ev.ended);
        assertEquals("WIN", g.result()); // the title comes after "Match Results", in the 3 s before the end
    }

    @Test
    void aLostSumoDuelEndsOnItsDefeatTitle() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nUnranked Match\n ▪ Map: TownRoad\n ▪ Opponent: PlayerR (Platinum V)\n", false, 28_580);
        d.chat("EnderLumi was hit into the void by PlayerR! FINAL KILL", false, 39_260);
        d.title("DEFEAT!", false, 39_260);
        d.tick(42_260);
        // 10.7 s, "Match started!" left out here: the death alone shows the match was on, so it is kept
        assertEquals(List.of("start", "DEATH", "end: title \"DEFEAT!\""), ev.log);
        assertNull(ev.started.get("kit")); // no queue message seen this time
        assertEquals("LOSS", ev.ended.result());
    }

    /**
     * 0.9.4: Minemen names the kit right after "Match started!" in every match (his detection log: 324 of 324) – also
     * after "Play again", where no queue message comes (100 of his games showed only "Unranked Match").
     */
    @Test
    void theKitComesWithMatchStarted() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nUnranked Match\n \u25CF Map: Village\n \u25CF Opponent: PlayerO (Silver III)\n \u25CF Ping: 213 ms\n", false, 0);
        d.chat("Match started!", false, 5_000);
        d.chat("        \n Block Fight        \n  Practice Block Placement PvP on a middle island! First to 50 hits wins!        \n        ",
            false, 5_000);
        assertEquals("Block Fight (Unranked Match)", d.game().modeLabel());
        d.chat("        \n Stick Fight        \n  Knock your opponent off! (Knockback Stick, Blocks)        \n        ", false, 6_000);
        assertEquals("Stick Fight", d.game().get("kit"));
        // someone's two lines in the chat are no kit (they have a name and a colon)
        d.chat("plyp: Q STICK FIGHT\nnow please!", false, 7_000);
        assertEquals("Stick Fight", d.game().get("kit"));
        // a duel request names the kit itself
        d.chat("Match Results (Click to view)", false, 40_000);
        d.chat("\nBed Fight Duel\n \u25CF Map: Mosque\n \u25CF Opponent: Player2407\n", false, 41_000);
        d.chat("Match started!", false, 46_000);
        d.chat("\nBed Fight\nBreak the other team's bed and eliminate them!\n", false, 46_000);
        assertEquals("Bed Fight Duel", d.game().modeLabel());
    }

    /** The client's first event (14 Dec 2026, 12:47–12:48, detection log): a Sumo event, out in his first round. */
    @Test
    void aMinemenEventFromItsRealChat() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nUnranked Match\n \u25CF Map: Backyard\n \u25CF Opponent: Player_N (Iron V)\n \u25CF Ping: 42 ms\n", false, 0);
        d.chat("Match started!", false, 5_000);
        d.chat("       \nSumo Event\n \u25CF Host: PlayerK\n \u25CF Players: 6\n { Starting in 00:15\n (CLICK TO JOIN)\n       ", false, 12_000);
        d.chat("EnderLumi forfeited.", false, 22_000);
        d.sidebar(" \u25CF Wins: 8,950", 22_200);
        d.chat("EnderLumi joined the event. (8/100)", false, 23_400);
        assertEquals(List.of("start", "GAME_START", "end: chat \"EnderLumi forfeited.\"", "start"), ev.log);
        assertEquals("LOSS", ev.ended.result()); // you forfeited the duel
        GameInfo event = d.game();
        assertEquals("Event", event.get("mode"));
        d.chat("The event starts in 3 seconds.", false, 23_800);
        d.sidebar("{ Starting in 00:03", 24_200);
        d.chat("Round 1: Pl4yJ vs. Player_H", false, 26_800);
        d.chat("Round started!", false, 29_800);
        d.chat("Player_H was eliminated by Pl4yJ. (8/100)", false, 38_700);
        d.chat("Round 4: EnderLumi vs. PlayerD", false, 68_800);
        assertEquals("PlayerD", event.get("opponent"));
        d.chat("Round started!", false, 72_800);
        d.chat("       \nSpectating Event\n \u25CF Event: Sumo\n \u25CF To leave, right click the nether star.\n       ", false, 77_300);
        d.chat("EnderLumi was eliminated by PlayerD. (5/100)", false, 77_300);
        d.tick(80_300);
        assertEquals(List.of("start", "GAME_START", "end: chat \"EnderLumi forfeited.\"", "start",
            "OTHER", "GAME_START", "OTHER", "DEATH", "end: chat \"EnderLumi was eliminated by PlayerD. (5/100)\""), ev.log);
        assertSame(event, ev.ended);
        assertEquals("Sumo (Event)", event.modeLabel());
        assertEquals("LOSS", event.result());
    }

    /**
     * His first tournament (15 Dec 2026, 22:15, detection log): "Tournament Match", map and opponent come as lines of
     * their own – like those of a duel request, which can come during any match.
     */
    @Test
    void aMinemenTournamentMatchFromItsRealChat() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        // announcements of the tournament and other players' duel requests before it: nothing for the next game
        d.chat("       \nTournament\n \u25CF Host: HostM\n \u25CF Mode: No Debuff (1v1)\n \u25CF Players: 7/42\n   Waiting for players...\n   \u2714 JOINED\n       ", false, 0);
        d.chat(" \u25CF Map: Neighbor", false, 1_000);
        d.chat("Round 1 starts in 00:01.", false, 30_000);
        d.chat("", false, 30_600);
        d.chat("Tournament Match", false, 30_600);
        d.chat(" \u25CF Map: Nyrelium", false, 30_601);
        d.chat(" \u25CF Opponent: plyb (41 ms)", false, 30_601);
        d.chat("", false, 30_602);
        d.chat("Tournament", false, 30_616);
        d.chat(" \u25CF Mode: No Debuff (1v1)", false, 30_616);
        d.chat(" \u25CF Round: 16th-Finals", false, 30_616);
        d.chat("Match started!", false, 35_592);
        d.chat("        \n No Debuff        \n  Eliminate your opponents! (Diamond Gear, Health Potions)        \n        ", false, 35_598);
        // a duel request during the match: its map is not this match's
        d.chat(" \u25CF Map: Volcano", false, 50_000);
        d.chat("EnderLumi was killed by plyb! FINAL KILL", false, 89_053);
        d.chat("Match Results (Click to view)", false, 89_054);
        d.title("plyb won the Match!", true, 89_056);
        d.title("DEFEAT!", false, 89_056);
        d.tick(93_000);
        assertEquals(List.of("start", "GAME_START", "DEATH", "end: chat \"Match Results (Click to view)\""), ev.log);
        GameInfo g = ev.ended;
        assertEquals("Nyrelium", g.get("map"));
        assertEquals("plyb", g.get("opponent"));
        assertEquals("No Debuff (Tournament Match, 16th-Finals)", g.modeLabel());
        assertEquals("LOSS", g.result());
    }

    /** Winning rounds of an event, then leaving it: back in the lobby (its sidebar) ends the recording. */
    @Test
    void anEventEndsWhenYouAreBackInTheLobby() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("EnderLumi joined the event. (3/100)", false, 0);
        d.chat("Round 2: Bob vs. EnderLumi", false, 30_000);
        assertEquals("Bob", d.game().get("opponent"));
        d.chat("Round started!", false, 34_000);
        d.chat("Bob was eliminated by EnderLumi. (2/100)", false, 40_000);
        d.sidebar("\u25CF Wins: 8,951", 70_000);
        d.tick(73_000);
        assertEquals(List.of("start", "GAME_START", "OTHER", "KILL", "end: sidebar \"\u25CF Wins: 8,951\""), ev.log);
        assertNull(ev.ended.result()); // how an event you win ends is not known yet
    }

    @Test
    void playAgainRightAfterTheEndGivesTheKitToTheNextGame() {
        // detection log of the client, 16:44:22–23: the next queue message comes 1 s after "Match Results"
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("       \nFireball Fight        \n \u25CF Ping Range: Off       \n   Searching for match...", false, 0);
        d.chat("\nUnranked Match\n \u25CF Map: Rocket\n \u25CF Opponent: PlayerC (Iron III)", false, 1_000);
        GameInfo first = d.game();
        d.chat("Match Results (Click to view)", false, 60_000);
        d.chat("       \nBed Fight         \n \u25CF Ping Range: Off        \n   Searching for match...", false, 60_800);
        d.chat("\nUnranked Match\n \u25CF Map: Mushroom\n \u25CF Opponent: PlayerC (Iron III)", false, 60_970);
        assertEquals("Fireball Fight", first.get("kit"));
        assertEquals("Rocket", first.get("map"));
        assertEquals("Bed Fight", d.game().get("kit"));
        assertEquals("Mushroom", d.game().get("map"));
        // the end delay was cut short by "Play again", the reason stays the real one (M7)
        assertEquals(List.of("start", "end: chat \"Match Results (Click to view)\"", "start"), ev.log);
    }

    /** M7: the ways a Minemen match ends without "Match Results", from two weeks of the client's chat. */
    @Test
    void ownForfeitCancelledMatchAndBackInTheLobby() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        // 2026-12-09 10:12: forfeited during the match – no results are sent
        d.chat("\nUnranked Match\n \u25CF Map: Autumn\n \u25CF Opponent: 2PQ\n \u25CF Ping: 24 ms\n", false, 0);
        d.chat("Match started!", false, 5_000);
        d.chat("EnderLumi forfeited.", false, 12_000);
        d.tick(15_000);
        // 2026-12-09 08:43: the match never started, you are queued again
        d.chat("\nUnranked Match\n \u25CF Map: Oasis\n \u25CF Opponent: PlayerS (Gold II)\n \u25CF Ping: 159 ms\n", false, 20_000);
        d.chat("       \nFireball Fight        \n \u25CF Ping Range: Off       \n   Searching for match...       \n", false, 26_000);
        d.tick(29_000);
        // 2026-12-04 11:28: back in the lobby
        d.chat("\nUnranked Match\n \u25CF Map: Mushroom\n \u25CF Opponent: p4layerthirteen (Diamond)\n", false, 40_000);
        assertEquals("Fireball Fight", d.game().get("kit")); // the queue message of the cancelled match
        d.chat("EU Classic Practice", false, 50_000);
        d.chat("\u25CF To play, right click your sword.", false, 50_000);
        d.tick(53_000);
        // the last two never got past the countdown ("Match started!" never came): their recordings are thrown away
        assertEquals(List.of("start", "GAME_START", "end: chat \"EnderLumi forfeited.\"",
            "start", "never began: chat \"Searching for match...\"",
            "start", "never began: chat \"\u25CF To play, right click your sword.\""), ev.log);
    }

    /** M7: 60 of 650 matches in the logs ended in the countdown, mostly an opponent who forfeited (dodging). */
    @Test
    void anOpponentWhoLeavesInTheCountdownIsNoGame() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        // 2026-12-04 10:58:26, then the next match one second later – eleven times in a row
        d.chat("\nUnranked Match\n \u25CF Map: Volcano\n \u25CF Opponent: pl4ye (Gold)\n \u25CF Ping: 30 ms\n", false, 0);
        d.chat("5...", false, 100);
        d.chat("pl4ye forfeited.", false, 400);
        d.chat("Match Results (Click to view)", false, 400);
        d.chat("\nUnranked Match\n \u25CF Map: Backyard\n \u25CF Opponent: pl4ye (Gold)\n \u25CF Ping: 30 ms\n", false, 1_200);
        // a real one: the countdown runs out and they fight – that game is kept
        d.chat("Match started!", false, 6_200);
        d.chat("pl4ye forfeited.", false, 14_000);
        d.chat("Match Results (Click to view)", false, 14_000);
        d.tick(17_000);
        assertEquals(List.of("start", "never began: chat \"Match Results (Click to view)\"",
            "start", "GAME_START", "end: chat \"Match Results (Click to view)\""), ev.log);
    }

    @Test
    void withoutItsStartMessageALongGameIsStillKept() {
        // if Minemen ever changed "Match started!", recordings must not vanish: only a short game counts as never begun
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nUnranked Match\n \u25CF Map: Rocket\n \u25CF Opponent: PlayerC (Iron III)", false, 0);
        d.chat("The match has begun!", false, 5_000);
        d.chat("Match Results (Click to view)", false, 15_000);
        d.tick(18_000);
        assertEquals(List.of("start", "end: chat \"Match Results (Click to view)\""), ev.log);
    }

    private static GameDetector hypixel(Events ev) {
        return new GameDetector(RuleSet.defaults().forAddress("mc.hypixel.net").forPlayer("EnderLumi"),
            GameDetector.Fallback.NONE, ev, null);
    }

    private static final String BOX = "▬".repeat(49);

    @Test
    void leavingAHypixelWaitingRoomIsNoGame() {
        // client's log, 10 Dec 02:13:41: into a Bed Wars waiting room ("+ (3/8) EnderLumi"), back to the lobby 5 s later
        Events ev = new Events();
        GameDetector d = hypixel(ev);
        d.hypixel(new GameDetector.HypixelLocation("mini20CG", "BEDWARS", null, "BEDWARS_EIGHT_ONE", "Vigilante"), 0);
        d.chat("+ (3/8) EnderLumi", false, 100);
        d.hypixel(new GameDetector.HypixelLocation("dynamiclobby7C", "BEDWARS", "bedwarslobby2", null, null), 5_400);
        // waiting 2 minutes for players and then leaving is no game either
        d.hypixel(new GameDetector.HypixelLocation("mini21AB", "BEDWARS", null, "BEDWARS_EIGHT_ONE", "Lotus"), 10_000);
        d.chat("The game starts in 20 seconds!", false, 100_000);
        d.hypixel(new GameDetector.HypixelLocation("dynamiclobby7C", "BEDWARS", "bedwarslobby2", null, null), 130_000);
        assertEquals(List.of("start", "never began: left the game (Hypixel location)",
            "start", "never began: left the game (Hypixel location)"), ev.log);
    }

    @Test
    void aHypixelGameBeginsWithItsHeaderBox() {
        // client's detection log, 9 Dec 15:57: countdown, then the "▬▬▬" box with the game's name – a short game stays
        Events ev = new Events();
        GameDetector d = hypixel(ev);
        d.hypixel(new GameDetector.HypixelLocation("mini182P", "BEDWARS", null, "BEDWARS_TWO_ONE_DUELS_RUSH", "Courtyard"), 0);
        d.chat("The game starts in 1 second!", false, 5_700);
        d.chat(BOX, false, 6_800);
        d.chat("                             Bed Wars Duels", false, 6_810);
        d.title("VICTORY!", false, 64_000);
        d.tick(68_000);
        assertEquals(List.of("start", "GAME_START", "end: title \"VICTORY!\""), ev.log);
        assertEquals("WIN", ev.ended.result());
    }

    /** His detection log (0.9.4): how Hypixel says who won. */
    @Test
    void hypixelResults() {
        Events ev = new Events();
        GameDetector d = hypixel(ev);
        // Bed Wars Duels, 9 Dec 15:58: out, then DEFEAT!
        d.hypixel(new GameDetector.HypixelLocation("mini211D", "BEDWARS", null, "BEDWARS_TWO_ONE_DUELS_RUSH", "Courtyard"), 0);
        d.chat(BOX, false, 6_000);
        d.title("You will no longer respawn!", true, 50_000);
        d.chat("You have been eliminated!", false, 50_000);
        assertEquals("LOSS", d.game().result());
        d.title("DEFEAT!", false, 51_000);
        d.tick(55_000);
        assertEquals("LOSS", ev.ended.result());
        // Bed Wars doubles, 15 Dec 18:48: GAME OVER!
        d.hypixel(new GameDetector.HypixelLocation("mini92DG", "BEDWARS", null, "BEDWARS_EIGHT_TWO", "Lotus"), 100_000);
        d.chat(BOX, false, 110_000);
        d.title("GAME OVER!", false, 400_000);
        d.tick(404_000);
        assertEquals("LOSS", ev.ended.result());
        // Bed Wars doubles: you are out for good, your team mate wins – the last one counts
        d.hypixel(new GameDetector.HypixelLocation("mini3AJ", "BEDWARS", null, "BEDWARS_EIGHT_TWO", "Lotus"), 500_000);
        d.chat(BOX, false, 510_000);
        d.title("You will no longer respawn!", true, 600_000);
        d.title("VICTORY!", false, 700_000);
        d.tick(704_000);
        assertEquals("WIN", ev.ended.result());
        // left before the end: nobody said who won
        d.hypixel(new GameDetector.HypixelLocation("mini19BT", "BEDWARS", null, "BEDWARS_EIGHT_TWO", "Lotus"), 800_000);
        d.chat(BOX, false, 810_000);
        d.hypixel(new GameDetector.HypixelLocation("dynamiclobby33C", "BEDWARS", "bedwarslobby4", null, null), 900_000);
        assertNull(ev.ended.result());
    }

    @Test
    void gamesUnderNineSecondsAreNeverKept() {
        // client's rule (0.9.1: 10 s, 0.9.7: 9 s): no game recording under 9 s – also when something happened in it
        String json = "{\"version\":1,\"servers\":[{\"name\":\"Test\",\"addressRegex\":\"^test\\\\.net$\","
            + "\"start\":[{\"source\":\"chat\",\"regex\":\"^Go!$\"}],\"end\":[{\"source\":\"chat\",\"regex\":\"^Over$\"}],"
            + "\"markers\":[{\"source\":\"chat\",\"regex\":\" killed you$\",\"type\":\"DEATH\"}]}]}";
        RuleSet rules = RuleSet.parse(json);
        assertTrue(rules.problems().isEmpty(), rules.problems().toString());
        Events ev = new Events();
        GameDetector d = new GameDetector(rules.forAddress("test.net").forPlayer("Me"), GameDetector.Fallback.NONE, ev, null);
        d.chat("Go!", false, 0);
        d.chat("Over", false, 8_900);       // 8.9 s: thrown away
        d.chat("Go!", false, 20_000);
        d.chat("Bob killed you", false, 23_000);
        d.chat("Over", false, 25_000);      // 5 s with a death: thrown away too (0.9.0 kept it)
        d.chat("Go!", false, 30_000);
        d.chat("Over", false, 39_100);      // 9.1 s: kept (until 0.9.6 thrown away)
        assertEquals(List.of("start", "never began: chat \"Over\"", "start", "DEATH", "never began: chat \"Over\"",
            "start", "end: chat \"Over\""), ev.log);
    }

    /**
     * His Sumo games of 16 Dec 2026 20:44–20:45 (detection log): rounds decided 3–5 s after "Match started!", 8.2 s
     * after the match header – 4 of 7 were thrown away until 0.9.6. Sumo (shortGames) is kept at any length once the
     * match began; a match the opponent left during the countdown still is not.
     */
    @Test
    void sumoGamesAreKeptHoweverShortOnceTheyBegan() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        // 20:44:19.494: the opponent forfeited in the countdown (no "Match started!")
        d.chat("\nUnranked Match\n \u25CF Map: Plains\n \u25CF Opponent: PlayerL (Platinum)\n \u25CF Ping: 35 ms\n", false, 0);
        d.chat("Match Results (Click to view)", false, 2_450);
        d.title("VICTORY!", false, 2_451);
        d.tick(5_500);
        // 20:44:51.243 – 20:44:59.444: 8.2 s
        d.chat("\nUnranked Match\n \u25CF Map: Boxing\n \u25CF Opponent: PlayerG0 (Iron II)\n \u25CF Ping: 63 ms\n", false, 31_749);
        d.chat("Match started!", false, 36_748);
        d.chat("        \n Sumo        \n  Knock your opponents off the platform!        \n        ", false, 36_749);
        d.chat("EnderLumi was hit into the void by PlayerG0! FINAL KILL", false, 39_949);
        d.chat("Match Results (Click to view)", false, 39_950);
        d.title("DEFEAT!", false, 39_951);
        d.tick(43_000);
        assertEquals(List.of("start", "never began: chat \"Match Results (Click to view)\"",
            "start", "GAME_START", "DEATH", "end: chat \"Match Results (Click to view)\""), ev.log);
        assertEquals("Sumo (Unranked Match)", ev.ended.modeLabel());
        assertEquals("LOSS", ev.ended.result());
    }

    /** The same short game of another kit is still thrown away (8.2 s). */
    @Test
    void otherShortGamesAreStillThrownAway() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nUnranked Match\n \u25CF Map: Boxing\n \u25CF Opponent: PlayerG0 (Iron II)\n \u25CF Ping: 63 ms\n", false, 0);
        d.chat("Match started!", false, 5_000);
        d.chat("        \n Boxing        \n  First to 100 hits wins!        \n        ", false, 5_001);
        d.chat("Match Results (Click to view)", false, 8_200);
        d.tick(11_500);
        assertEquals(List.of("start", "GAME_START", "never began: chat \"Match Results (Click to view)\""), ev.log);
    }

    @Test
    void duelRequestsPartiesAndBridgeRounds() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nFireball Fight Duel\n \u25CF Map: Mosque\n \u25CF Opponent: Player2407\n \u25CF Ping: 62 ms\n", false, 0);
        assertEquals("Fireball Fight Duel", d.game().modeLabel());
        assertEquals("Player2407", d.game().get("opponent"));
        d.chat("Match Results (Click to view)", false, 60_000);
        d.tick(63_000);
        d.chat("\nParty Split\n \u25CF Map: Cave\n \u25CF Opponent: PlayerF\n \u25CF Ping: 13 ms\n", false, 70_000);
        assertEquals("Party Split \u00B7 Map Cave \u00B7 vs PlayerF", d.game().summary("Map", "vs"));
        d.chat("\nEnderLumi scored!\n1 - 0\n", false, 80_000);
        d.chat("Round started!", false, 83_000);
        d.chat("\ncoolcrafter12 scored!\n1 - 1\n", false, 90_000);
        assertEquals(List.of("start", "end: chat \"Match Results (Click to view)\"", "start", "OBJECTIVE", "OTHER", "OTHER"), ev.log);
    }

    /** The client's first ranked matches (detection log, 10 Dec 00:03): the header has a "Rating" line. */
    @Test
    void rankedMatches() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nRanked Match\n \u25CF Map: Desert\n \u25CF Opponent: PlayerI\n \u25CF Rating: 1,408 (+408)\n \u25CF Ping: 59 ms\n ", false, 0);
        assertEquals("Ranked Match", d.game().get("mode"));
        assertEquals("PlayerI", d.game().get("opponent"));
        d.chat("Match started!", false, 5_000);
        d.chat("Match Results (Click to view)", false, 21_200);
        // queued again right after: the next game gets the ranked kit
        d.chat("        \nArcher \u272BRanked        \n \u25CF ELO Range: 898 \u00BB 1,098        \n \u25CF Ping Range: Off        \n   Searching for match...        \n        ", false, 22_200);
        d.tick(24_200);
        d.chat("\nRanked Match\n \u25CF Map: Canyon\n \u25CF Opponent: Someone\n \u25CF Rating: 1,390 (-18)\n \u25CF Ping: 40 ms\n ", false, 40_000);
        assertEquals("Archer \u272BRanked", d.game().get("kit"));
        assertEquals(List.of("start", "GAME_START", "end: chat \"Match Results (Click to view)\"", "start"), ev.log);
    }

    @Test
    void aMessageThatMatchesTwiceStartsOneGame() {
        RuleSet set = RuleSet.parse("{\"servers\":[{\"name\":\"X\",\"addressRegex\":\"x\",\"start\":["
            + "{\"source\":\"chat\",\"regex\":\"^Unranked Match$\"},{\"source\":\"chatMessage\",\"regex\":\"Map: \"}]}]}");
        Events ev = new Events();
        GameDetector d = new GameDetector(set.servers().get(0).forPlayer("Me"), GameDetector.Fallback.NONE, ev, null);
        d.chat("\nUnranked Match\n Map: Tropic\n", false, 0);
        assertEquals(List.of("start"), ev.log);
    }

    @Test
    void disconnectingEndsTheGame() {
        Events ev = new Events();
        GameDetector d = minemen(ev);
        d.chat("\nRanked Match\n \u25CF Map: Rocket\n \u25CF Opponent: PlayerC (Iron III)", false, 0);
        d.chat("Match started!", false, 5_000);
        d.disconnect(30_000);
        assertEquals(List.of("start", "GAME_START", "end: disconnected"), ev.log);
    }

    @Test
    void hypixelGamesComeFromTheLocation() {
        Events ev = new Events();
        ServerRules hy = RuleSet.defaults().forAddress("mc.hypixel.net").forPlayer("EnderLumi");
        GameDetector d = new GameDetector(hy, GameDetector.Fallback.NONE, ev, null);
        d.hypixel(new GameDetector.HypixelLocation("lobby7", "BEDWARS", "bedwarslobby7", null, null), 0);
        assertEquals(GameDetector.State.IDLE, d.state());
        d.hypixel(new GameDetector.HypixelLocation("mini123A", "BEDWARS", null, "BEDWARS_EIGHT_TWO", "Lighthouse"), 1_000);
        assertEquals(GameDetector.State.IN_GAME, d.state());
        assertEquals("BEDWARS_EIGHT_TWO", d.game().get("mode"));
        assertEquals("Lighthouse", d.game().get("map"));
        assertEquals("Bedwars Eight Two \u00B7 Map Lighthouse", d.game().summary("Map", "vs"));
        // "play again": the next game server ends this game and starts the next
        d.hypixel(new GameDetector.HypixelLocation("mini45B", "BEDWARS", null, "BEDWARS_EIGHT_TWO", "Aquarium"), 500_000);
        assertEquals("Aquarium", d.game().get("map"));
        d.title("§6§lVICTORY!", false, 900_000);
        d.tick(903_000);
        assertEquals(GameDetector.State.IDLE, d.state());
        d.hypixel(new GameDetector.HypixelLocation("lobby7", "BEDWARS", "bedwarslobby7", null, null), 905_000);
        d.hypixel(new GameDetector.HypixelLocation("mini9C", "SKYBLOCK", null, "hub", "Hub"), 910_000);
        assertEquals(GameDetector.State.IDLE, d.state());
        assertEquals(List.of("start", "end: next game (Hypixel location)", "start", "end: title \"VICTORY!\""), ev.log);
    }

    @Test
    void unknownServersFollowTheFallback() {
        Events ev = new Events();
        GameDetector none = new GameDetector(null, GameDetector.Fallback.NONE, ev, null);
        none.worldChange(0);
        none.chat("Match Results", false, 1);
        assertTrue(ev.log.isEmpty());
        GameDetector every = new GameDetector(null, GameDetector.Fallback.EVERY_WORLD, ev, null);
        every.worldChange(0);
        every.worldChange(60_000);
        every.disconnect(90_000);
        assertEquals(List.of("start", "end: new world", "start", "end: disconnected"), ev.log);
    }

    /** 0.9.4: one file per server in servers/ – added in front of the shipped rules, a same name replaces one. */
    @Test
    void ownServerFilesAreAddedToTheShippedRules() {
        RuleSet own = RuleSet.parse("{\"name\":\"Some Network\",\"addressRegex\":\"(^|\\\\.)some\\\\.net$\","
            + "\"start\":[{\"source\":\"chat\",\"regex\":\"^The game begins!$\",\"set\":{\"mode\":\"Skywars\"}}],"
            + "\"end\":[{\"source\":\"chat\",\"regex\":\"^Game over$\"}],"
            + "\"result\":[{\"source\":\"title\",\"regex\":\"^You won$\",\"result\":\"WIN\"},"
            + "{\"source\":\"title\",\"regex\":\"^You died$\",\"result\":\"maybe\"}]}");
        assertEquals(List.of("Some Network result: \"result\" must be WIN, LOSS or DRAW"), own.problems());
        RuleSet hypixelToo = RuleSet.parse("{\"servers\":[{\"name\":\"hypixel\",\"addressRegex\":\"hypixel\\\\.net$\"}]}");
        RuleSet all = RuleSet.merge(List.of(own, hypixelToo), RuleSet.defaults());
        assertEquals(List.of("Some Network", "hypixel", "Minemen Club"), all.servers().stream().map(ServerRules::name).toList());
        assertTrue(all.problems().isEmpty());
        assertTrue(all.forAddress("mc.hypixel.net").start().isEmpty()); // yours replaced the shipped one
        Events ev = new Events();
        GameDetector d = new GameDetector(all.forAddress("play.some.net").forPlayer("Me"), GameDetector.Fallback.NONE, ev, null);
        d.chat("The game begins!", false, 0);
        assertEquals("Skywars", d.game().modeLabel());
        d.title("You won", false, 30_000);
        d.chat("Game over", false, 31_000);
        assertEquals("WIN", ev.ended.result());
        assertEquals(List.of("start", "end: chat \"Game over\""), ev.log);
    }

    @Test
    void brokenRulesAreReportedNotThrown() {
        RuleSet r = RuleSet.parse("{\"servers\":[{\"name\":\"X\",\"addressRegex\":\"x\\\\.org\",\"start\":[{\"source\":\"chat\",\"regex\":\"(\"},"
            + "{\"source\":\"smoke\",\"regex\":\"a\"},{\"source\":\"chat\",\"regex\":\"^go$\"}]}]}");
        assertEquals(2, r.problems().size());
        assertEquals(1, r.servers().get(0).start().size());
        assertTrue(RuleSet.parse("not json").problems().get(0).startsWith("rules:"));
    }

    @Test
    void modeLabels() {
        GameInfo g = new GameInfo("Hypixel", 0);
        g.put("gameType", "SKYWARS");
        g.put("mode", "SOLO_NORMAL");
        assertEquals("Skywars Solo Normal", g.modeLabel());
        g.put("kit", "Sumo");
        assertEquals("Sumo (SOLO_NORMAL)", g.modeLabel());
        GameInfo duel = new GameInfo("Minemen Club", 0);
        duel.put("kit", "Bridge");
        assertEquals("Bridge", duel.modeLabel());
        duel.put("mode", "Bridge Duel");
        assertEquals("Bridge Duel", duel.modeLabel());
        assertEquals("Fireball Fight", GameInfo.pretty("Fireball Fight"));
    }

    @Test
    void textHelpers() {
        assertEquals("VICTORY!", GameDetector.plain("§6§lVICTORY!"));
        assertEquals(List.of("a", "b"), GameDetector.lines("  \n §ea \n\n b "));
    }
}
