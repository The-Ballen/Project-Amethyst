# Project Amethyst

Implementação de um simulador de Máquina de Turing determinística de fita única em Java, com suporte a definição de regras e carregamento de funções de transição a partir de arquivos externos.

## Pré-requisitos

* **Java Development Kit (JDK):** Versão 17 ou superior.
* **Python 3 (opcional):** Necessário apenas caso deseje reexecutar o script de treinamento das jogadas ótimas.

Para verificar se o Java já está instalado corretamente, execute:

```bash
java -version
```

## Compilação

A compilação e empacotamento é feita automaticamente via Gradle Wrapper. Na raiz do projeto, execute o comando correspondente ao seu sistema operacional para compilar o código-fonte e gerar o pacote `.jar` executável:

### Windows

```powershell
.\gradlew.bat build
```

### Linux / macOS (Bash)

Caso seja a primeira execução, garanta permissão de execução ao script e inicie o build:

```bash
chmod +x ./gradlew
./gradlew build
```

## Execução

Para executar o pacote compilado, utilize o comando `java -jar` apontando para o arquivo gerado:

### Windows (PowerShell)

Para a correta exibição de símbolos matemáticos no console do Windows, configure a codificação de saída para UTF-8 antes de executar:

```powershell
# Configura a codificação de saída como UTF-8
[console]::OutputEncoding = [System.Text.Encoding]::UTF8

# Executa o pacote compilado
java -jar .\build\libs\Automata.jar
```

### Windows (CMD)

```cmd
:: Configura a codificação de saída como UTF-8
chcp 65001

:: Executa o pacote compilado
java -jar .\build\libs\Automata.jar
```

### Linux / macOS (Bash)

```bash
java -jar ./build/libs/Automata.jar
```

## Treinamento e Geração das Regras

> Para facilitar a utilização do projeto, o repositório já inclui versões prontas tanto do JSON de jogadas ótimas (`src/TTT_Learning/Optimal_TicTacToe_Moves.json`) quanto do arquivo de transições da Máquina de Turing (`src/com/amethyst/automata/machine/transition/rules/tmt/TicTacToeTransitions.tmt`). Como tanto o treinamento (com semente fixa) quanto a geração do `.tmt` são determinísticos, reexecutá-los é opcional e produz exatamente os mesmos resultados.

Caso ainda queira reproduzir o treinamento completo, siga os passos a seguir:

### 1. Treinamento das jogadas ótimas

O script utiliza a biblioteca padrão do Python 3 e grava o arquivo `Optimal_TicTacToe_Moves.json` no diretório atual. Execute-o a partir da pasta `src/TTT_Learning`:

```bash
cd src/TTT_Learning
python train_tictactoe_qlearning.py
```

### 2. Geração do arquivo de transições (`.tmt`)

Esse projeto utiliza um arquivo externo contendo uma lista com todas as transições (e, consequentemente, estados) da máquina para evitar códigos-fonte gigantes. Esse arquivo de transições possui a extensão `.tmt` (*Turing Machine Transitions*) e cada linha possui uma transição matemática no formato: `δ(q, a) = (p, b, D)`, onde `q` é o estado atual, `a` é o símbolo lido na fita, `p` é o estado que a máquina deverá assumir, `b` é o símbolo que será escrito na fita e `D` é a direção de movimento da cabeça da fita (`L` | `S` | `R`); além de permitir comentários em linhas iniciadas com `//` ou `#`.

Após compilar o projeto com o Gradle, execute o gerador `TicTacToeTmtGenerator` passando o caminho do JSON de jogadas como argumento. Opcionalmente, é possível informar um segundo argumento com o caminho de saída (se omitido, o arquivo padrão `src/com/amethyst/automata/machine/transition/rules/tmt/TicTacToeTransitions.tmt` é atualizado):

#### Windows (PowerShell)

```powershell
[console]::OutputEncoding = [System.Text.Encoding]::UTF8
java -cp .\build\libs\Automata.jar com.amethyst.automata.machine.transition.rules.TicTacToeTmtGenerator src\TTT_Learning\Optimal_TicTacToe_Moves.json
```

#### Linux / macOS (Bash)

```bash
java -cp ./build/libs/Automata.jar com.amethyst.automata.machine.transition.rules.TicTacToeTmtGenerator src/TTT_Learning/Optimal_TicTacToe_Moves.json
```

## Licença

Distribuído sob a licença <a href="https://www.gnu.org/licenses/gpl-3.0">GNU General Public License v3.0</a>.
