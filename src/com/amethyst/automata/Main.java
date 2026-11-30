package com.amethyst.automata;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;

import com.amethyst.automata.machine.ComputationResult;
import com.amethyst.automata.machine.TuringMachine;
import com.amethyst.automata.machine.Verdict;
import com.amethyst.automata.machine.transition.rules.TicTacToeTmtGenerator;

public class Main {
    private static final String EMPTY_BOARD_TAPE = "___#___#___";
    private static final String GAME_OVER_SUFFIX = "=OVER";
    private static final int BOARD_TAPE_LENGTH = 11;

    // Combinações de índices (0 a 8) que representam linhas vencedoras no tabuleiro
    private static final int[][] WINNING_LINES = {
        {0, 1, 2}, {3, 4, 5}, {6, 7, 8},
        {0, 3, 6}, {1, 4, 7}, {2, 5, 8},
        {0, 4, 8}, {2, 4, 6}
    };

    public static void main(String[] args) {
        // Permite informar um caminho alternativo de .tmt via argumento, ou usa o caminho padrão
        Path rulesPath = (args.length > 0) ? Path.of(args[0]) : TicTacToeTmtGenerator.DEFAULT_OUTPUT_PATH;

        if (!Files.exists(rulesPath)) {
            System.err.println("Arquivo de transições da máquina não encontrado: " + rulesPath.toAbsolutePath());
            System.err.println("Gere o arquivo executando TicTacToeTmtGenerator ou informe o caminho como argumento.");
            System.exit(1);
        }

        System.out.println("\nX----- PROJECT AMETHYST - JOGO DA VELHA -----X\n");
        System.out.println("Carregando regras de transição da máquina...");

        // Instancia a Máquina de Turing a partir do arquivo .tmt gerado
        TuringMachine amethyst = TuringMachine.fromFile(rulesPath);
        System.out.println(
            "Amethyst pronta. (" + amethyst.getTransitionFunction().totalRules() + " transições carregadas)\n"
        );

        try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
            // Define quem inicia a partida e qual peça o jogador humano usará
            boolean humanStarts = askIfHumanStarts(scanner);
            char humanSymbol = humanStarts ? askHumanSymbol(scanner) : 'X'; // Se a máquina iniciar, o humano sempre ficará com 'X'
            char machineSymbol = (humanSymbol == 'X') ? 'O' : 'X'; // A máquina sempre usa o símbolo oposto ao do humano

            System.out.printf(
                "\nVocê joga com '%c' | Amethyst joga com '%c'.\n\n",
                humanSymbol,
                machineSymbol
            );

            String currentTape = EMPTY_BOARD_TAPE;

            // Se a máquina começa, ela recebe a fita vazia e faz a primeira jogada (sempre 'O')
            if (!humanStarts) {
                System.out.println();
                currentTape = runAmethystTurn(amethyst, currentTape, humanSymbol, machineSymbol);
                if (currentTape == null) {
                    return;
                }
            }

            // Loop da partida: jogador escreve sua jogada na fita -> entrega a fita para a Amethyst -> repete
            while (true) {
                printBoardWithGuide(currentTape);

                Integer chosenCell = askHumanMove(scanner, currentTape, humanSymbol);
                if (chosenCell == null) {
                    System.out.println("\nPartida encerrada pelo jogador.");
                    return;
                }

                // Simula o jogador escrevendo sua jogada diretamente na fita
                currentTape = writeMoveToTape(currentTape, chosenCell, humanSymbol);
                System.out.printf(
                    "\nVocê escreveu '%c' na casa %d -> Fita entregue à Amethyst: \"%s\"\n",
                    humanSymbol,
                    chosenCell,
                    currentTape
                );

                System.out.println();

                // Entrega a fita atualizada para a máquina computar
                currentTape = runAmethystTurn(amethyst, currentTape, humanSymbol, machineSymbol);
                if (currentTape == null) {
                    return;
                }
            }
        }
    }

    /**
     * Executa a computação da Amethyst sobre a fita atual.
     * Retorna a nova fita do tabuleiro se a partida continuar, ou null se a partida
     * terminar (caso a máquina decrete fim de jogo ou rejeite a entrada).
     */
    private static String runAmethystTurn(TuringMachine amethyst, String inputTape, char humanSymbol, char machineSymbol) {
        ComputationResult result = amethyst.compute(inputTape);
        String finalTape = result.finalTapeWord().toString();

        System.out.printf(
            "Amethyst -> Veredito: %s | Fita Final: \"%s\" | Passos: %d\n",
            result.verdict(),
            finalTape,
            result.stepsExecuted()
        );

        // Se a máquina rejeitar o tabuleiro, encerra imediatamente
        if (result.verdict() == Verdict.REJECT) {
            System.out.println("\nAmethyst rejeitou o tabuleiro na fita. Partida encerrada.");
            return null;
        }

        // Verifica se a máquina sinalizou o fim da partida escrevendo "=OVER" na fita
        boolean isGameOver = finalTape.endsWith(GAME_OVER_SUFFIX);
        String nextBoardTape = isGameOver
            ? finalTape.substring(0, finalTape.length() - GAME_OVER_SUFFIX.length())
            : finalTape;

        // Identifica qual casa a Amethyst preencheu (caso o jogo já não estivesse encerrado antes)
        int machineCell = findChangedCell(inputTape, nextBoardTape);
        if (machineCell >= 0) {
            System.out.printf("Amethyst jogou '%c' na casa %d.\n", machineSymbol, machineCell);
        }

        if (isGameOver) {
            printBoardWithGuide(nextBoardTape);
            printGameOverSummary(nextBoardTape, humanSymbol, machineSymbol);
            return null;
        }

        return nextBoardTape;
    }

    /**
     * Pergunta ao usuário se deseja iniciar a partida ou deixar a Amethyst começar.
     */
    private static boolean askIfHumanStarts(Scanner scanner) {
        while (true) {
            System.out.println("Quem deve começar a partida?");
            System.out.println("  [1] Você começa (e escolhe jogar com \'X\' ou \'O\')");
            System.out.println("  [2] Amethyst começa (jogando com \'O\')");
            System.out.print("Escolha (1 ou 2): ");

            if (!scanner.hasNextLine()) {
                return true;
            }

            String input = scanner.nextLine().trim();
            if (input.equals("1")) {
                return true;
            }
            if (input.equals("2")) {
                return false;
            }
            System.out.println("Opção inválida. Digite 1 ou 2.\n");
        }
    }

    /**
     * Pergunta qual símbolo ('X' ou 'O') o jogador deseja usar quando começa a partida.
     */
    private static char askHumanSymbol(Scanner scanner) {
        while (true) {
            System.out.print("Escolha sua peça (\'X\'' ou \'O\''): ");

            if (!scanner.hasNextLine()) {
                return 'X';
            }

            String input = scanner.nextLine().trim().toUpperCase();
            if (input.equals("X")) {
                return 'X';
            }
            if (input.equals("O")) {
                return 'O';
            }
            System.out.println("Símbolo inválido. Digite \'X\'' ou \'O\''.");
        }
    }

    /**
     * Lê a casa (0 a 8) escolhida pelo jogador, validando se está livre na fita.
     * Retorna null caso o jogador digite "sair" ou a entrada seja encerrada.
     */
    private static Integer askHumanMove(Scanner scanner, String boardTape, char humanSymbol) {
        while (true) {
            System.out.printf("Sua vez ('%c'). Digite a casa (0-8) ou 'sair': ", humanSymbol);

            if (!scanner.hasNextLine()) {
                return null;
            }

            String input = scanner.nextLine().trim();
            if (input.equalsIgnoreCase("sair")) {
                return null;
            }

            int cell;
            try {
                cell = Integer.parseInt(input);
            } catch (NumberFormatException e) {
                System.out.println("Entrada inválida. Informe um número de 0 a 8.");
                continue;
            }

            if (cell < 0 || cell > 8) {
                System.out.println("Posição fora do intervalo. Escolha um número entre 0 e 8.");
                continue;
            }

            int tapeIndex = cellToTapeIndex(cell);
            if (boardTape.charAt(tapeIndex) != '_') {
                System.out.println("A casa " + cell + " já está ocupada! Escolha outra posição.");
                continue;
            }

            return cell;
        }
    }

    /**
     * Escreve a peça do jogador na posição correspondente da string da fita (11 caracteres).
     */
    private static String writeMoveToTape(String boardTape, int cell, char symbol) {
        int tapeIndex = cellToTapeIndex(cell);
        StringBuilder updated = new StringBuilder(boardTape);
        updated.setCharAt(tapeIndex, symbol);
        return updated.toString();
    }

    /**
     * Converte o índice da casa do tabuleiro (0..8) para o índice na fita (0..10).
     */
    private static int cellToTapeIndex(int cell) {
        return cell + (cell / 3);
    }

    /**
     * Compara duas fitas de tabuleiro e retorna a casa (0..8) alterada, ou -1 se forem idênticas.
     */
    private static int findChangedCell(String beforeTape, String afterTape) {
        if (beforeTape.length() != BOARD_TAPE_LENGTH || afterTape.length() != BOARD_TAPE_LENGTH) {
            return -1;
        }

        for (int cell = 0; cell < 9; cell++) {
            int tapeIndex = cellToTapeIndex(cell);
            if (beforeTape.charAt(tapeIndex) != afterTape.charAt(tapeIndex)) {
                return cell;
            }
        }
        return -1;
    }

    /**
     * Imprime o tabuleiro formatado no terminal ao lado do guia numérico de posições (0 a 8).
     */
    private static void printBoardWithGuide(String boardTape) {
        System.out.println();
        System.out.println("   Tabuleiro Atual           Posições (0-8)");

        for (int row = 0; row < 3; row++) {
            int baseCell = row * 3;
            char c0 = formatCell(boardTape.charAt(cellToTapeIndex(baseCell)));
            char c1 = formatCell(boardTape.charAt(cellToTapeIndex(baseCell + 1)));
            char c2 = formatCell(boardTape.charAt(cellToTapeIndex(baseCell + 2)));

            System.out.printf(
                "      %c | %c | %c                %d | %d | %d\n",
                c0, c1, c2,
                baseCell, baseCell + 1, baseCell + 2
            );

            if (row < 2) {
                System.out.println("     ---+---+---              ---+---+---");
            }
        }

        System.out.println("   Fita: \"" + boardTape + "\"\n");
    }

    private static char formatCell(char rawCell) {
        return (rawCell == '_') ? ' ' : rawCell;
    }

    /**
     * Exibe o resultado final da partida após a máquina sinalizar fim de jogo.
     */
    private static void printGameOverSummary(String finalBoardTape, char humanSymbol, char machineSymbol) {
        Character winner = detectWinner(finalBoardTape);

        System.out.println("-----------------------------------------");
        if (winner == null) {
            System.out.println("|         FIM DE JOGO: Empate!          |");
        } else if (winner == machineSymbol) {
            System.out.println("|   FIM DE JOGO: Vitória da Amethyst!   |");
        } else if (winner == humanSymbol) {
            System.out.println("|       FIM DE JOGO: Você venceu!       |");
        } else {
            System.out.println("| FIM DE JOGO: Vitória de '" + winner + "'! |");
        }
        System.out.println("-----------------------------------------");
    }

    /**
     * Identifica o vencedor ('X' ou 'O') no tabuleiro final apenas para exibição da mensagem.
     */
    private static Character detectWinner(String boardTape) {
        if (boardTape.length() != BOARD_TAPE_LENGTH) {
            return null;
        }

        for (int[] line : WINNING_LINES) {
            char a = boardTape.charAt(cellToTapeIndex(line[0]));
            char b = boardTape.charAt(cellToTapeIndex(line[1]));
            char c = boardTape.charAt(cellToTapeIndex(line[2]));
            if (a != '_' && a == b && b == c) {
                return a;
            }
        }
        return null;
    }
}
