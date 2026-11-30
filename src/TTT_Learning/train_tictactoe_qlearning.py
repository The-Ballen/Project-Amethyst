"""
Treinamento de Q-Learning Tabular para Jogo da Velha (Tic-Tac-Toe).

Treina um agente de Aprendizado por Reforço do zero para encontrar as jogadas
matematicamente ótimas em todos os estados válidos do Jogo da Velha, seguindo
a convenção de fita e turnos de uma Máquina de Turing.

Saída gerada:
    Optimal_TicTacToe_Moves.json
"""

from __future__ import annotations

import json
import random
import time
from collections import deque
from pathlib import Path
from typing import Dict, List, Optional, Set, Tuple

# --- Constantes do jogo e hiperparâmetros de treinamento ---

EMPTY = "_"
PLAYER_X = "X"
PLAYER_O = "O"
ROW_SEPARATOR = "#"

# Todas as 8 combinações de índices (0 a 8) que formam uma vitória no tabuleiro
WINNING_LINES: Tuple[Tuple[int, int, int], ...] = (
    (0, 1, 2),  # Linha superior
    (3, 4, 5),  # Linha do meio
    (6, 7, 8),  # Linha inferior
    (0, 3, 6),  # Coluna esquerda
    (1, 4, 7),  # Coluna do meio
    (2, 5, 8),  # Coluna direita
    (0, 4, 8),  # Diagonal principal
    (2, 4, 6),  # Diagonal secundária
)

# Prioridade determinística de desempate quando duas ações têm o mesmo valor Q:
# centro (4) -> cantos (0, 2, 6, 8) -> bordas (1, 3, 5, 7)
TIE_BREAK_PRIORITY: Tuple[int, ...] = (4, 0, 2, 6, 8, 1, 3, 5, 7)

# Hiperparâmetros do Q-Learning Tabular (ambiente determinístico de soma zero)
GAMMA = 0.95                 # Fator de desconto (prefere vitórias mais rápidas)
ALPHA = 0.50                 # Taxa de aprendizado (rápida em ambiente determinístico)
EPSILON_START = 1.00         # Exploração inicial (100%)
EPSILON_END = 0.05           # Exploração mínima mantida durante o treino
INITIAL_EPISODES = 250_000   # Episódios iniciais de self-play + exploring starts
REFINEMENT_EPISODES = 50_000 # Episódios extras caso algum estado ainda não convirja
Q_TOLERANCE = 1e-6           # Tolerância numérica para empate entre valores Q
RANDOM_SEED = 42             # Semente fixa para reprodutibilidade

OUTPUT_FILENAME = "Optimal_TicTacToe_Moves.json"

# Tipos auxiliares
Board = str                  # String de 9 caracteres (ex.: "X_O______")
Player = str                 # "X" ou "O"
State = Tuple[Board, Player] # Par (tabuleiro, jogador da vez)

# --- Funções auxiliares de representação e regras do jogo ---

def board_to_tape(board: Board) -> str:
    """Converte o tabuleiro interno (9 chars) para o formato da fita (11 chars)."""
    return f"{board[0:3]}{ROW_SEPARATOR}{board[3:6]}{ROW_SEPARATOR}{board[6:9]}"


def opponent_of(player: Player) -> Player:
    """Retorna o símbolo do adversário."""
    return PLAYER_O if player == PLAYER_X else PLAYER_X


def get_winner(board: Board) -> Optional[Player]:
    """Retorna 'X' ou 'O' se houver vencedor, ou None caso contrário."""
    for a, b, c in WINNING_LINES:
        cell = board[a]
        if cell != EMPTY and cell == board[b] == board[c]:
            return cell
    return None


def is_full(board: Board) -> bool:
    """Retorna True se todas as 9 casas do tabuleiro estiverem preenchidas."""
    return EMPTY not in board


def is_terminal(board: Board) -> bool:
    """Retorna True se o jogo já terminou (vitória de alguém ou empate)."""
    return get_winner(board) is not None or is_full(board)


def get_valid_actions(board: Board) -> List[int]:
    """Retorna os índices (0 a 8) de todas as casas vazias do tabuleiro."""
    return [idx for idx, cell in enumerate(board) if cell == EMPTY]


def apply_move(board: Board, action: int, player: Player) -> Board:
    """Retorna um novo tabuleiro após aplicar a jogada 'player' na casa 'action'."""
    return board[:action] + player + board[action + 1:]


def get_machine_turn(board: Board) -> Player:
    """
    Determina de quem é a vez:
      - Se #(O) == #(X) + 1: vez de 'X'
      - Se #(X) == #(O) ou #(X) == #(O) + 1: vez de 'O'
    """
    count_x = board.count(PLAYER_X)
    count_o = board.count(PLAYER_O)
    if count_o == count_x + 1:
        return PLAYER_X
    return PLAYER_O


# --- Geração do espaço de estados válidos ---

def generate_reachable_states() -> Tuple[Set[Board], Set[Board], List[State]]:
    """
    Percorre todas as partidas legais possíveis (começando por 'O' ou por 'X')
    via Busca em Largura.

    Retorna:
        all_valid_boards: conjunto de todos os tabuleiros válidos (terminais e não-terminais).
        terminal_boards: subconjunto dos tabuleiros já encerrados.
        playable_states: lista de todos os pares (tabuleiro, jogador) não-terminais
                         alcançáveis para uso no treinamento de RL.
    """
    empty_board = EMPTY * 9
    visited_states: Set[State] = set()
    all_valid_boards: Set[Board] = set()
    terminal_boards: Set[Board] = set()
    playable_states: List[State] = []

    queue: deque[State] = deque([
        (empty_board, PLAYER_O),  # Partidas iniciadas por O (máquina ou humano)
        (empty_board, PLAYER_X),  # Partidas iniciadas por X (humano)
    ])

    while queue:
        board, player = queue.popleft()
        state = (board, player)
        if state in visited_states:
            continue
        visited_states.add(state)
        all_valid_boards.add(board)

        if is_terminal(board):
            terminal_boards.add(board)
            continue

        playable_states.append(state)
        next_player = opponent_of(player)
        for action in get_valid_actions(board):
            next_board = apply_move(board, action, player)
            next_state = (next_board, next_player)
            if next_state not in visited_states:
                queue.append(next_state)

    return all_valid_boards, terminal_boards, playable_states


# --- Agente de Q-Learning Tabular (Minimax Self-Play + Exploring Starts) ---

class MinimaxQLearningAgent:
    """
    Agente de Q-Learning Tabular para jogos determinísticos de soma zero.

    A função Q(s, a) estima o retorno descontado esperado para o jogador da vez
    no estado s = (tabuleiro, jogador) ao executar a ação a.
    """

    def __init__(self, gamma: float = GAMMA, alpha: float = ALPHA) -> None:
        self.gamma = gamma
        self.alpha = alpha
        self.q_table: Dict[State, Dict[int, float]] = {}

    def initialize_states(self, playable_states: List[State]) -> None:
        """Inicializa Q(s, a) = 0.0 para todas as ações válidas de cada estado."""
        for state in playable_states:
            board, _ = state
            self.q_table[state] = {action: 0.0 for action in get_valid_actions(board)}

    def select_action(self, state: State, epsilon: float, rng: random.Random) -> int:
        """Seleciona uma ação via política epsilon-greedy."""
        actions_q = self.q_table[state]
        if rng.random() < epsilon:
            return rng.choice(list(actions_q.keys()))
        return self.best_action(state)

    def best_action(self, state: State) -> int:
        """
        Retorna a melhor ação segundo a tabela Q, aplicando desempate
        determinístico (centro -> cantos -> bordas) dentro de Q_TOLERANCE.
        """
        actions_q = self.q_table[state]
        max_q = max(actions_q.values())
        best_candidates = [
            action for action, q_val in actions_q.items()
            if abs(q_val - max_q) <= Q_TOLERANCE
        ]
        for preferred in TIE_BREAK_PRIORITY:
            if preferred in best_candidates:
                return preferred
        return best_candidates[0]

    def update(self, state: State, action: int, next_board: Board) -> bool:
        """
        Aplica a atualização de Bellman de soma zero (Minimax Q-Learning):
            - Se a jogada vence imediatamente: alvo = +1.0
            - Se a jogada empata (tabuleiro cheio): alvo = 0.0
            - Caso contrário: alvo = -gamma * max_{a'} Q(s', a')

        Retorna True se o episódio terminou após a jogada.
        """
        _, player = state
        winner = get_winner(next_board)

        if winner == player:
            target = 1.0
            done = True
        elif is_full(next_board):
            target = 0.0
            done = True
        else:
            next_state = (next_board, opponent_of(player))
            opponent_best_q = max(self.q_table[next_state].values())
            # Como o jogo é de soma zero, o ganho do oponente é a perda do jogador atual
            target = -self.gamma * opponent_best_q
            done = False

        current_q = self.q_table[state][action]
        self.q_table[state][action] = current_q + self.alpha * (target - current_q)
        return done

    def train(
        self,
        playable_states: List[State],
        episodes: int,
        rng: random.Random,
        focus_states: Optional[List[State]] = None,
    ) -> None:
        """
        Executa episódios de self-play combinados com Exploring Starts.

        Se 'focus_states' for fornecido, prioriza iniciar episódios a partir
        desses estados para acelerar a convergência fina de casos raros.
        """
        empty_starts: List[State] = [(EMPTY * 9, PLAYER_O), (EMPTY * 9, PLAYER_X)]
        pool = focus_states if focus_states else playable_states

        for ep in range(episodes):
            # Decaimento linear de epsilon ao longo dos episódios
            progress = ep / max(1, episodes - 1)
            epsilon = EPSILON_START + (EPSILON_END - EPSILON_START) * progress

            # 20% Partidas completas desde o início, 80% Exploring Starts
            if not focus_states and rng.random() < 0.20:
                state = rng.choice(empty_starts)
            else:
                state = rng.choice(pool)

            # Simula o episódio até atingir um estado terminal
            while True:
                board, player = state
                action = self.select_action(state, epsilon, rng)
                next_board = apply_move(board, action, player)
                done = self.update(state, action, next_board)
                if done:
                    break
                state = (next_board, opponent_of(player))


# --- Audição Matemática (Minimax com memorização) ---

class MinimaxAuditor:
    """
    Calcula o valor teórico exato (com o mesmo fator de desconto GAMMA) de
    qualquer estado/ação para auditar 100% das decisões aprendidas pelo RL.
    """

    def __init__(self, gamma: float = GAMMA) -> None:
        self.gamma = gamma
        self._value_cache: Dict[State, float] = {}

    def evaluate_state(self, state: State) -> float:
        """Retorna o valor ótimo exato V*(s) do ponto de vista do jogador da vez."""
        if state in self._value_cache:
            return self._value_cache[state]

        board, _ = state
        best_val = -float("inf")

        for action in get_valid_actions(board):
            val = self.evaluate_action(state, action)
            if val > best_val:
                best_val = val

        self._value_cache[state] = best_val
        return best_val

    def evaluate_action(self, state: State, action: int) -> float:
        """Retorna o valor ótimo exato Q*(s, a)."""
        board, player = state
        next_board = apply_move(board, action, player)
        winner = get_winner(next_board)

        if winner == player:
            return 1.0
        if is_full(next_board):
            return 0.0

        next_state = (next_board, opponent_of(player))
        return -self.gamma * self.evaluate_state(next_state)

    def find_suboptimal_states(
        self,
        agent: MinimaxQLearningAgent,
        states_to_check: List[State],
    ) -> List[State]:
        """Retorna todos os estados onde a ação escolhida pelo agente não é ótima."""
        suboptimal: List[State] = []
        for state in states_to_check:
            optimal_value = self.evaluate_state(state)
            chosen_action = agent.best_action(state)
            chosen_value = self.evaluate_action(state, chosen_action)

            if abs(chosen_value - optimal_value) > Q_TOLERANCE:
                suboptimal.append(state)
        return suboptimal


# --- Exportação (JSON) ---

def build_json_payload(
    all_valid_boards: Set[Board],
    terminal_boards: Set[Board],
    agent: MinimaxQLearningAgent,
    total_episodes: int,
    optimality_verified: bool,
) -> dict:
    """
    Constrói a estrutura JSON final mapeando cada tabuleiro válido (no formato
    de 11 caracteres da fita) para suas decisões de jogada e encerramento.
    """
    states_output: Dict[str, dict] = {}

    for board in sorted(all_valid_boards):
        tape_board = board_to_tape(board)

        if board in terminal_boards:
            states_output[tape_board] = {
                "already_ended": True,
                "move": None,
                "ends_game": False,
            }
            continue

        player = get_machine_turn(board)
        best_pos = agent.best_action((board, player))
        next_board = apply_move(board, best_pos, player)

        states_output[tape_board] = {
            "already_ended": False,
            "move": f"{best_pos}{player}",
            "ends_game": is_terminal(next_board),
        }

    return {
        "metadata": {
            "algorithm": "Tabular Minimax Q-Learning (Self-Play + Exploring Starts)",
            "gamma": GAMMA,
            "alpha": ALPHA,
            "total_training_episodes": total_episodes,
            "total_valid_states": len(all_valid_boards),
            "already_ended_states": len(terminal_boards),
            "playable_states": len(all_valid_boards) - len(terminal_boards),
            "optimality_verified": optimality_verified,
        },
        "states": states_output,
    }


# --- Fluxo principal ---

def main() -> None:
    start_time = time.perf_counter()
    rng = random.Random(RANDOM_SEED)

    print("[1/4] Gerando espaço de estados válidos...")
    all_valid_boards, terminal_boards, playable_states = generate_reachable_states()
    machine_playable_states: List[State] = [
        (board, get_machine_turn(board))
        for board in all_valid_boards
        if board not in terminal_boards
    ]
    print(
        f"      Tabuleiros válidos: {len(all_valid_boards)} "
        f"(jogáveis: {len(machine_playable_states)}, já encerrados: {len(terminal_boards)})"
    )

    print(f"[2/4] Treinando Q-Learning Tabular ({INITIAL_EPISODES:,} episódios)...")
    agent = MinimaxQLearningAgent(gamma=GAMMA, alpha=ALPHA)
    agent.initialize_states(playable_states)
    agent.train(playable_states, episodes=INITIAL_EPISODES, rng=rng)
    total_episodes = INITIAL_EPISODES

    print("[3/4] Auditando otimalidade dos estados...")
    auditor = MinimaxAuditor(gamma=GAMMA)
    suboptimal = auditor.find_suboptimal_states(agent, machine_playable_states)

    # Caso algum estado raro ainda apresente divergência, executa refinamento focado
    refinement_round = 0
    while suboptimal and refinement_round < 10:
        refinement_round += 1
        print(
            f"      Rodada de refinamento {refinement_round}: "
            f"{len(suboptimal)} estado(s) divergente(s). Treinando mais {REFINEMENT_EPISODES:,} episódios..."
        )
        agent.train(
            playable_states,
            episodes=REFINEMENT_EPISODES,
            rng=rng,
            focus_states=suboptimal,
        )
        total_episodes += REFINEMENT_EPISODES
        suboptimal = auditor.find_suboptimal_states(agent, machine_playable_states)

    optimality_verified = len(suboptimal) == 0
    if not optimality_verified:
        raise RuntimeError(
            f"Falha na convergência: ainda restam {len(suboptimal)} estados subótimos."
        )
    print("      Auditoria concluída: 100% dos estados com jogadas matematicamente ótimas!")

    print(f"[4/4] Exportando resultados para '{OUTPUT_FILENAME}'...")
    payload = build_json_payload(
        all_valid_boards=all_valid_boards,
        terminal_boards=terminal_boards,
        agent=agent,
        total_episodes=total_episodes,
        optimality_verified=optimality_verified,
    )

    output_path = Path(OUTPUT_FILENAME)
    with output_path.open("w", encoding="utf-8") as json_file:
        json.dump(payload, json_file, indent=2, ensure_ascii=False)

    elapsed = time.perf_counter() - start_time
    print()
    print(f"Concluído com sucesso em {elapsed:.2f}s!")
    print(f"Arquivo salvo em: {output_path.resolve()}")


if __name__ == "__main__":
    main()