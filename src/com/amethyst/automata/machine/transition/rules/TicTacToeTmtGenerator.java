package com.amethyst.automata.machine.transition.rules;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.amethyst.automata.machine.exception.AutomatonException;

public final class TicTacToeTmtGenerator {
    // Caminho padrão do arquivo .tmt gerado quando nenhum caminho de saída é informado via CLI
    public static final Path DEFAULT_OUTPUT_PATH = Path.of(
        "src", "com", "amethyst", "automata", "machine", "transition", "rules", "tmt",
        "TicTacToeTransitions.tmt"
    );

    // Constantes estruturais da fita e do tabuleiro do Jogo da Velha
    private static final int BOARD_TAPE_LENGTH = 11;
    private static final int MAX_BACK_STEPS = 10;
    private static final char[] BOARD_SYMBOLS = {'X', 'O', '_', '#'};
    private static final char BLANK_CHAR = '~';

    // Ordem determinística dos símbolos para manter as transições da Fase 1 consistentes (_, X, O, #)
    private static final String PREFIX_SYMBOL_ORDER = "_XO#";
    private static final Comparator<String> PREFIX_COMPARATOR = (a, b) -> {
        int minLen = Math.min(a.length(), b.length());
        for (int i = 0; i < minLen; i++) {
            int cmp = Integer.compare(
                PREFIX_SYMBOL_ORDER.indexOf(a.charAt(i)),
                PREFIX_SYMBOL_ORDER.indexOf(b.charAt(i))
            );
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(a.length(), b.length());
    };

    /**
     * Não instancie essa classe.
     */
    private TicTacToeTmtGenerator() {}

    /**
     * Representa a decisão ótima para um tabuleiro válido carregado do JSON.
     */
    private record BoardDecision(
        String boardTape,
        boolean alreadyEnded,
        Integer targetCell,
        Character playerSymbol,
        boolean endsGame
    ) {}

    /**
     * Resumo estatístico da geração do arquivo .tmt.
     */
    public record GenerationStats(
        int totalBoards,
        int alreadyEndedBoards,
        int normalMoveBoards,
        int decisiveMoveBoards,
        int totalTransitions
    ) {}

    /**
     * Ponto de entrada via linha de comando.
     * Uso: TicTacToeTmtGenerator <caminho-do-json> [caminho-de-saida.tmt]
     */
    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) {
            System.err.println(
                "Uso: java -cp <classpath> com.amethyst.automata.machine.transition.rules.TicTacToeTmtGenerator " +
                "<caminho-do-json> [caminho-de-saida.tmt]"
            );
            System.exit(1);
        }

        Path jsonInputPath = Path.of(args[0]);
        Path tmtOutputPath = (args.length == 2) ? Path.of(args[1]) : DEFAULT_OUTPUT_PATH;

        System.out.println("Lendo JSON de jogadas ótimas: " + jsonInputPath.toAbsolutePath());
        GenerationStats stats = generate(jsonInputPath, tmtOutputPath);

        System.out.println("Arquivo .tmt gerado com sucesso em: " + tmtOutputPath.toAbsolutePath());
        System.out.printf(
            "Resumo: %d tabuleiros válidos (%d já encerrados, %d jogadas normais, %d jogadas decisivas) | %d transições geradas.%n",
            stats.totalBoards(),
            stats.alreadyEndedBoards(),
            stats.normalMoveBoards(),
            stats.decisiveMoveBoards(),
            stats.totalTransitions()
        );
    }

    /**
     * Lê o JSON de jogadas ótimas e gera o arquivo .tmt completo em UTF-8.
     */
    public static GenerationStats generate(Path jsonInputPath, Path tmtOutputPath) {
        Objects.requireNonNull(jsonInputPath, "O caminho do arquivo JSON de entrada não pode ser nulo.");
        Objects.requireNonNull(tmtOutputPath, "O caminho do arquivo .tmt de saída não pode ser nulo.");

        // Carrega e valida todos os estados do arquivo JSON
        Map<String, BoardDecision> decisions = loadDecisionsFromJson(jsonInputPath);

        if (decisions.isEmpty()) {
            throw new AutomatonException("O objeto \"states\" do JSON não contém nenhum tabuleiro válido.");
        }

        // Separa os tabuleiros em suas 3 categorias para a Fase 2 (Decisão)
        List<BoardDecision> alreadyEndedList = new ArrayList<>();
        List<BoardDecision> normalMoveList = new ArrayList<>();
        List<BoardDecision> decisiveMoveList = new ArrayList<>();

        for (BoardDecision decision : decisions.values()) {
            if (decision.alreadyEnded()) {
                alreadyEndedList.add(decision);
            } else if (decision.endsGame()) {
                decisiveMoveList.add(decision);
            } else {
                normalMoveList.add(decision);
            }
        }

        try {
            // Garante que o diretório pai do arquivo de saída exista
            Path parentDir = tmtOutputPath.getParent();
            if (parentDir != null) {
                Files.createDirectories(parentDir);
            }

            int totalTransitions = 0;

            // Escreve o arquivo .tmt em UTF-8 para preservar o símbolo 'δ' e acentuação PT-BR
            try (BufferedWriter writer = Files.newBufferedWriter(tmtOutputPath, StandardCharsets.UTF_8)) {
                totalTransitions += writePhase1BoardIdentification(writer, decisions.keySet());
                writer.write("\n");

                totalTransitions += writePhase2Decision(writer, alreadyEndedList, normalMoveList, decisiveMoveList);
                writer.write("\n");

                totalTransitions += writePhase3HeadReturn(writer);
                writer.write("\n");

                totalTransitions += writePhase4WriteMove(writer);
                writer.write("\n");

                totalTransitions += writePhase5GameEnd(writer);
            }

            return new GenerationStats(
                decisions.size(),
                alreadyEndedList.size(),
                normalMoveList.size(),
                decisiveMoveList.size(),
                totalTransitions
            );
        } catch (IOException e) {
            throw new AutomatonException("Erro ao gravar o arquivo de transições: " + tmtOutputPath, e);
        }
    }

    /**
     * Escreve a Fase 1: Identifica os 11 caracteres do tabuleiro.
     */
    private static int writePhase1BoardIdentification(BufferedWriter writer, Set<String> validBoards) throws IOException {
        int count = 0;
        writer.write("// ---------- 1. FASE DE IDENTIFICAÇÃO DO TABULEIRO ----------\n");

        // Percorre cada uma das 11 posições da fita (índices 0 a 10)
        for (int pos = 0; pos < BOARD_TAPE_LENGTH; pos++) {
            writer.write("\n");
            if (pos == 0) {
                writer.write("// --- Posição 0 (Estado Inicial, Casa 0) ---\n");
            } else {
                writer.write("// --- Posição " + pos + " ---\n");
            }

            // Coleta todos os prefixos únicos de tamanho
            Set<String> prefixesAtDepth = new TreeSet<>(PREFIX_COMPARATOR);
            for (String board : validBoards) {
                prefixesAtDepth.add(board.substring(0, pos + 1));
            }

            // Emite a transição correspondente a cada prefixo válido nessa posição
            for (String nextPrefix : prefixesAtDepth) {
                char readChar = nextPrefix.charAt(pos);
                String currentState = (pos == 0) ? "START" : "GAME_ID." + nextPrefix.substring(0, pos);
                String nextState = "GAME_ID." + nextPrefix;

                writeRule(writer, currentState, readChar, nextState, readChar, 'R');
                count++;
            }
        }

        return count;
    }

    /**
     * Escreve a Fase 2: decisões tomadas ao ler o espaço branco após identificar o tabuleiro.
     */
    private static int writePhase2Decision(
                BufferedWriter writer,
                List<BoardDecision> alreadyEndedList,
                List<BoardDecision> normalMoveList,
                List<BoardDecision> decisiveMoveList
            ) throws IOException {

        int count = 0;
        writer.write("// ---------- 2. FASE DE DECISÃO ----------\n\n");

        // 2.1. Jogos já encerrados na entrada: mantém o espaço branco e vai direto escrever "=OVER"
        writer.write("// --- 2.1. Jogos já encerrados na entrada ---\n");
        for (BoardDecision decision : alreadyEndedList) {
            writeRule(writer, "GAME_ID." + decision.boardTape(), BLANK_CHAR, "GAME_END_WRITE_=", BLANK_CHAR, 'S');
            count++;
        }

        // 2.2. Jogadas normais: inicia retorno até a casa escolhida (jogo continua após escrita)
        writer.write("\n// --- 2.2. Jogadas normais (jogo continua após a jogada) ---\n");
        for (BoardDecision decision : normalMoveList) {
            String nextState = resolveReturnEntryState(decision.targetCell(), decision.playerSymbol(), false);
            writeRule(writer, "GAME_ID." + decision.boardTape(), BLANK_CHAR, nextState, BLANK_CHAR, 'L');
            count++;
        }

        // 2.3. Jogadas decisivas: inicia retorno com sufixo _END (jogo termina após escrita)
        writer.write("\n// --- 2.3. Jogadas decisivas (vitória / derrota / empate após a jogada da máquina) ---\n");
        for (BoardDecision decision : decisiveMoveList) {
            String nextState = resolveReturnEntryState(decision.targetCell(), decision.playerSymbol(), true);
            writeRule(writer, "GAME_ID." + decision.boardTape(), BLANK_CHAR, nextState, BLANK_CHAR, 'L');
            count++;
        }

        return count;
    }

    /**
     * Escreve a Fase 3: cadeias de retorno da cabeça (BACK_10 até BACK_1) para jogadas normais e decisivas.
     */
    private static int writePhase3HeadReturn(BufferedWriter writer) throws IOException {
        int count = 0;
        writer.write("// ---------- 3. FASE DE RETORNO DA CABEÇA ----------\n\n");

        writer.write("// --- 3.1. Retorno Normal (Peça X) ---\n");
        count += writeReturnChain(writer, 'X', false);

        writer.write("\n// --- 3.2. Retorno Normal (Peça O) ---\n");
        count += writeReturnChain(writer, 'O', false);

        writer.write("\n// --- 3.3. Retorno Decisivo (Peça X) ---\n");
        count += writeReturnChain(writer, 'X', true);

        writer.write("\n// --- 3.4. Retorno Decisivo (Peça O) ---\n");
        count += writeReturnChain(writer, 'O', true);

        return count;
    }

    /**
     * Escreve uma cadeia completa de retorno (BACK_10 até BACK_1 com transição para GAME_PLAY_HERE).
     */
    private static int writeReturnChain(BufferedWriter writer, char player, boolean isEnd) throws IOException {
        int count = 0;
        String suffix = isEnd ? "_END" : "";

        for (int k = MAX_BACK_STEPS; k >= 1; k--) {
            String currentState = "BACK_" + k + "_" + player + suffix;
            String nextState = (k == 1)
                ? "GAME_PLAY_HERE_" + player + suffix
                : "BACK_" + (k - 1) + "_" + player + suffix;

            // Atravessa qualquer símbolo do tabuleiro mantendo-o intacto e recuando para a esquerda
            for (char sym : BOARD_SYMBOLS) {
                writeRule(writer, currentState, sym, nextState, sym, 'L');
                count++;
            }
        }

        return count;
    }

    /**
     * Escreve a Fase 4: escrita da jogada escolhida sobre a casa vazia.
     */
    private static int writePhase4WriteMove(BufferedWriter writer) throws IOException {
        int count = 0;
        writer.write("// ---------- 4. ESCRITA DA JOGADA ----------\n\n");

        writer.write("// --- 4.1. Jogo continua, transita para ACCEPT ---\n");
        writeRule(writer, "GAME_PLAY_HERE_X", '_', "ACCEPT", 'X', 'S');
        writeRule(writer, "GAME_PLAY_HERE_O", '_', "ACCEPT", 'O', 'S');
        count += 2;

        writer.write("\n// --- 4.2. Jogo encerra, transita para GAME_END_MOVE ---\n");
        writeRule(writer, "GAME_PLAY_HERE_X_END", '_', "GAME_END_MOVE", 'X', 'R');
        writeRule(writer, "GAME_PLAY_HERE_O_END", '_', "GAME_END_MOVE", 'O', 'R');
        count += 2;

        return count;
    }

    /**
     * Escreve a Fase 5: avanço até o fim do tabuleiro e escrita sequencial de "=OVER".
     */
    private static int writePhase5GameEnd(BufferedWriter writer) throws IOException {
        int count = 0;
        writer.write("// ---------- 5. Fase de Encerramento (escreve \"=OVER\" ao lado do tabuleiro na fita) ----------\n\n");

        writer.write("// --- 5.1. Avanço até o primeiro espaço vazio da fita (~) ---\n");
        for (char sym : BOARD_SYMBOLS) {
            writeRule(writer, "GAME_END_MOVE", sym, "GAME_END_MOVE", sym, 'R');
            count++;
        }
        writeRule(writer, "GAME_END_MOVE", BLANK_CHAR, "GAME_END_WRITE_=", BLANK_CHAR, 'S');
        count++;

        writer.write("\n// --- 5.2. Escrita sequencial de \"=OVER\" e transição para ACCEPT ---\n");
        writeRule(writer, "GAME_END_WRITE_=", BLANK_CHAR, "GAME_END_WRITE_O", '=', 'R');
        writeRule(writer, "GAME_END_WRITE_O", BLANK_CHAR, "GAME_END_WRITE_V", 'O', 'R');
        writeRule(writer, "GAME_END_WRITE_V", BLANK_CHAR, "GAME_END_WRITE_E", 'V', 'R');
        writeRule(writer, "GAME_END_WRITE_E", BLANK_CHAR, "GAME_END_WRITE_R", 'E', 'R');
        writeRule(writer, "GAME_END_WRITE_R", BLANK_CHAR, "ACCEPT", 'R', 'S');
        count += 5;

        return count;
    }

    /**
     * Calcula o estado de entrada na cadeia de retorno para a casa (0..8) escolhida.
     */
    private static String resolveReturnEntryState(int cellIndex, char player, boolean isEnd) {
        int tapeIndex = cellIndex + (cellIndex / 3);
        int backSteps = MAX_BACK_STEPS - tapeIndex;
        String suffix = isEnd ? "_END" : "";

        if (backSteps == 0) {
            return "GAME_PLAY_HERE_" + player + suffix;
        }
        return "BACK_" + backSteps + "_" + player + suffix;
    }

    /**
     * Escreve uma regra formal no formato: δ(estadoAtual, simboloLido) = (proximoEstado, simboloEscrito, D)
     */
    private static void writeRule(
            BufferedWriter writer,
            String currentState,
            char readSymbol,
            String nextState,
            char writeSymbol,
            char direction) throws IOException {

        writer.write("δ(");
        writer.write(currentState);
        writer.write(", ");
        writer.write(readSymbol);
        writer.write(") = (");
        writer.write(nextState);
        writer.write(", ");
        writer.write(writeSymbol);
        writer.write(", ");
        writer.write(direction);
        writer.write(")\n");
    }

    /**
     * Lê o arquivo JSON em UTF-8 e extrai o mapa ordenado de decisões por tabuleiro.
     */
    private static Map<String, BoardDecision> loadDecisionsFromJson(Path jsonInputPath) {
        String content;
        try {
            content = Files.readString(jsonInputPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AutomatonException("Erro ao abrir o arquivo JSON de jogadas: " + jsonInputPath, e);
        }

        // Faz o parsing do JSON
        Object parsedRoot = new SimpleJsonParser(content).parseRoot();
        Map<String, Object> rootObject = requireJsonObject(parsedRoot, "A raiz do JSON deve ser um objeto.");

        Object rawStates = rootObject.get("states");
        Map<String, Object> statesObject = requireJsonObject(
            rawStates,
            "O JSON deve conter um objeto \"states\" com os tabuleiros válidos."
        );

        Map<String, BoardDecision> decisions = new TreeMap<>();

        for (Map.Entry<String, Object> entry : statesObject.entrySet()) {
            String boardKey = entry.getKey();
            validateBoardTapeFormat(boardKey);

            Map<String, Object> stateData = requireJsonObject(
                entry.getValue(),
                "O estado \"" + boardKey + "\" deve mapear para um objeto JSON."
            );

            boolean alreadyEnded = requireBooleanField(stateData, "already_ended", boardKey);
            boolean endsGame = requireBooleanField(stateData, "ends_game", boardKey);

            if (!stateData.containsKey("move")) {
                throw new AutomatonException("Campo \"move\" ausente no tabuleiro \"" + boardKey + "\".");
            }
            Object rawMove = stateData.get("move");

            Integer targetCell = null;
            Character playerSymbol = null;

            if (alreadyEnded) {
                if (rawMove != null) {
                    throw new AutomatonException(
                        "O tabuleiro já encerrado \"" + boardKey + "\" deveria possuir \"move\": null, mas recebeu \"" + rawMove + "\"."
                    );
                }
            } else {
                if (!(rawMove instanceof String moveStr) || moveStr.length() != 2) {
                    throw new AutomatonException(
                        "Jogada inválida no tabuleiro \"" + boardKey + "\": esperado string de 2 caracteres (ex.: \"4X\"), encontrado: " + rawMove
                    );
                }

                char cellChar = moveStr.charAt(0);
                char playerChar = moveStr.charAt(1);

                if (cellChar < '0' || cellChar > '8') {
                    throw new AutomatonException(
                        "Índice de casa inválido '" + cellChar + "' na jogada \"" + moveStr + "\" do tabuleiro \"" + boardKey + "\"."
                    );
                }
                if (playerChar != 'X' && playerChar != 'O') {
                    throw new AutomatonException(
                        "Símbolo de jogador inválido '" + playerChar + "' na jogada \"" + moveStr + "\" do tabuleiro \"" + boardKey + "\"."
                    );
                }

                int cellIndex = cellChar - '0';     // Converte um caractere de um número em um inteiro equivalente
                int tapeIndex = cellIndex + (cellIndex / 3);

                // Valida se a casa escolhida realmente está vazia no tabuleiro de entrada
                if (boardKey.charAt(tapeIndex) != '_') {
                    throw new AutomatonException(
                        "A jogada \"" + moveStr + "\" tenta escrever na casa " + cellIndex +
                        ", que já está ocupada no tabuleiro \"" + boardKey + "\"."
                    );
                }

                targetCell = cellIndex;
                playerSymbol = playerChar;
            }

            decisions.put(boardKey, new BoardDecision(boardKey, alreadyEnded, targetCell, playerSymbol, endsGame));
        }

        return decisions;
    }

    /**
     * Valida se a chave do tabuleiro segue estritamente o formato de 11 caracteres "___#___#___".
     */
    private static void validateBoardTapeFormat(String boardKey) {
        if (boardKey == null || boardKey.length() != BOARD_TAPE_LENGTH) {
            throw new AutomatonException(
                "Tabuleiro inválido no JSON: \"" + boardKey + "\". Esperados 11 caracteres."
            );
        }

        for (int i = 0; i < BOARD_TAPE_LENGTH; i++) {
            char c = boardKey.charAt(i);
            if (i == 3 || i == 7) {
                if (c != '#') {
                    throw new AutomatonException(
                        "Separador '#' esperado na posição " + i + " do tabuleiro \"" + boardKey + "\"."
                    );
                }
            } else if (c != 'X' && c != 'O' && c != '_') {
                throw new AutomatonException(
                    "Símbolo inválido '" + c + "' na posição " + i + " do tabuleiro \"" + boardKey + "\"."
                );
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireJsonObject(Object value, String errorMessage) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new AutomatonException(errorMessage);
        }
        return (Map<String, Object>) map;
    }

    private static boolean requireBooleanField(Map<String, Object> object, String fieldName, String boardKey) {
        Object value = object.get(fieldName);
        if (!(value instanceof Boolean boolValue)) {
            throw new AutomatonException(
                "Campo booleano \"" + fieldName + "\" ausente ou inválido no tabuleiro \"" + boardKey + "\"."
            );
        }
        return boolValue;
    }

    /**
     * Parser JSON recursivo leve.
     * Suporta objetos, arrays, strings (com escapes), números, booleanos e null.
     */
    private static final class SimpleJsonParser {
        private final String input;
        private int position;

        private SimpleJsonParser(String input) {
            this.input = input;
            this.position = 0;
        }

        private Object parseRoot() {
            skipWhitespace();
            Object value = parseValue();
            skipWhitespace();
            if (position < input.length()) {
                throw new AutomatonException(
                    "Conteúdo inesperado após o fim do JSON na posição " + position + "."
                );
            }
            return value;
        }

        private Object parseValue() {
            skipWhitespace();
            if (position >= input.length()) {
                throw new AutomatonException("Fim inesperado do JSON na posição " + position + ".");
            }

            char c = input.charAt(position);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw new AutomatonException(
                        "Caractere inesperado '" + c + "' ao interpretar JSON na posição " + position + "."
                    );
                }
            };
        }

        private Map<String, Object> parseObject() {
            expectChar('{');
            skipWhitespace();

            Map<String, Object> map = new LinkedHashMap<>();
            if (peek('}')) {
                position++;
                return map;
            }

            while (true) {
                skipWhitespace();
                String key = parseString();
                skipWhitespace();
                expectChar(':');
                Object value = parseValue();
                map.put(key, value);

                skipWhitespace();
                if (peek(',')) {
                    position++;
                } else if (peek('}')) {
                    position++;
                    return map;
                } else {
                    throw new AutomatonException(
                        "Esperado ',' ou '}' no objeto JSON na posição " + position + "."
                    );
                }
            }
        }

        private List<Object> parseArray() {
            expectChar('[');
            skipWhitespace();

            List<Object> list = new ArrayList<>();
            if (peek(']')) {
                position++;
                return list;
            }

            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(',')) {
                    position++;
                } else if (peek(']')) {
                    position++;
                    return list;
                } else {
                    throw new AutomatonException(
                        "Esperado ',' ou ']' no array JSON na posição " + position + "."
                    );
                }
            }
        }

        private String parseString() {
            expectChar('"');
            StringBuilder sb = new StringBuilder();

            while (position < input.length()) {
                char c = input.charAt(position++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (position >= input.length()) {
                        throw new AutomatonException("Sequência de escape incompleta na string JSON.");
                    }
                    char escaped = input.charAt(position++);
                    switch (escaped) {
                        case '"', '\\', '/' -> sb.append(escaped);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (position + 4 > input.length()) {
                                throw new AutomatonException("Escape Unicode incompleto na string JSON.");
                            }
                            String hex = input.substring(position, position + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            position += 4;
                        }
                        default -> throw new AutomatonException(
                            "Caractere de escape inválido '\\" + escaped + "' na string JSON."
                        );
                    }
                } else {
                    sb.append(c);
                }
            }

            throw new AutomatonException("String JSON não terminada.");
        }

        private Object parseLiteral(String expected, Object value) {
            if (!input.startsWith(expected, position)) {
                throw new AutomatonException(
                    "Literal JSON inválido na posição " + position + " (esperado \"" + expected + "\")."
                );
            }
            position += expected.length();
            return value;
        }

        private Number parseNumber() {
            int start = position;
            if (peek('-')) {
                position++;
            }
            while (position < input.length() && Character.isDigit(input.charAt(position))) {
                position++;
            }

            boolean isDecimal = false;
            if (peek('.')) {
                isDecimal = true;
                position++;
                while (position < input.length() && Character.isDigit(input.charAt(position))) {
                    position++;
                }
            }
            if (peek('e') || peek('E')) {
                isDecimal = true;
                position++;
                if (peek('+') || peek('-')) {
                    position++;
                }
                while (position < input.length() && Character.isDigit(input.charAt(position))) {
                    position++;
                }
            }

            String token = input.substring(start, position);
            try {
                return isDecimal ? Double.parseDouble(token) : Long.parseLong(token);
            } catch (NumberFormatException e) {
                throw new AutomatonException("Número JSON inválido \"" + token + "\" na posição " + start + ".", e);
            }
        }

        private void skipWhitespace() {
            while (position < input.length()) {
                char c = input.charAt(position);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    position++;
                } else {
                    break;
                }
            }
        }

        private boolean peek(char expected) {
            return position < input.length() && input.charAt(position) == expected;
        }

        private void expectChar(char expected) {
            if (!peek(expected)) {
                throw new AutomatonException(
                    "Esperado '" + expected + "' na posição " + position + " do JSON."
                );
            }
            position++;
        }
    }
}
