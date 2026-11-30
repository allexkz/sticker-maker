<p align="center">
  <img src="docs/icon.svg" width="120" alt="Ícone do Sticker Maker">
</p>

# Simple Sticker Maker

Aplicativo Android para criar figurinhas e pacotes de figurinhas para o WhatsApp a partir de imagens da galeria.

- Sem anúncios, cadastro ou login.
- Não solicita permissão de acesso à internet. Todo o processamento acontece no aparelho.
- APK de aproximadamente 172 KB.
- Compilado sem Gradle e sem Android Studio, apenas com as ferramentas de linha de comando do Android SDK. O projeto tem poucos arquivos e nenhuma dependência externa no código nativo, o que facilita a manutenção e os testes.

O mesmo código funciona de duas formas:

- **App Android** (`android/`): cria pacotes de figurinhas com título e autor e os envia para o WhatsApp. O WhatsApp só aceita figurinhas externas vindas de um aplicativo instalado no aparelho.
- **Site** (`index.html`): o mesmo editor no navegador, para baixar figurinhas individuais em `.webp`. Um site não consegue enviar figurinhas para o WhatsApp.

> Este projeto não tem relação com o WhatsApp ou com a Meta.

## Funcionalidades

- Enquadramento em um quadro de 512×512: arraste para mover e use o gesto de pinça para ampliar ou reduzir.
- Atalhos para caber, preencher e centralizar a imagem.
- Recorte opcional, livre ou quadrado.
- De 1 a 3 emojis por figurinha, usados pela busca de figurinhas do WhatsApp.
- Pacotes de 3 a 30 figurinhas, com título e autor opcionais.
- Alterações em um pacote já adicionado são refletidas no WhatsApp sem precisar adicioná-lo novamente.
- Tema claro e escuro, de acordo com a configuração do aparelho.

## Uso

1. Instale `android/build/simple-sticker-maker.apk` no aparelho. Transfira o arquivo para o celular, abra-o e permita a instalação de apps desconhecidos quando o Android solicitar. Na primeira instalação, o Play Protect pode exibir um aviso: selecione *Instalar mesmo assim*.
2. Abra o **Sticker Maker** e toque em **Novo pacote**. O título e o autor são opcionais. Quando ficam em branco, o app envia um caractere invisível (U+3164), pois o WhatsApp não aceita pacotes com nome ou autor vazio.
3. Toque em **Nova figurinha**, escolha a imagem, ajuste o enquadramento, informe de 1 a 3 emojis e toque em **Salvar no pacote**.
4. Com pelo menos 3 figurinhas, toque em **Adicionar ao WhatsApp** e confirme.

Limitações:

- Apenas figurinhas estáticas.
- Imagens em HEIC/HEIF podem não abrir. Nesse caso, use JPG ou PNG.

## Arquitetura

O app tem duas camadas: a interface, em HTML, CSS e JavaScript, e uma camada nativa em Java, que se comunica com o Android e com o WhatsApp.

### Interface (JavaScript)

- A imagem é desenhada em um `<canvas>`, onde acontecem o enquadramento e o recorte.
- A figurinha é exportada em WebP com até 100 KB. Se o arquivo ultrapassar o limite, a exportação é repetida com qualidades menores até caber.
- Quando o navegador não gera WebP nativamente (caso do Safari no iOS), é usado o codificador `@jsquash/webp`, compilado para WebAssembly e distribuído sob a licença Apache-2.0, em `vendor/webp/`.

### Camada nativa (Java)

| Classe | Função |
| --- | --- |
| `MainActivity` | Abre um `WebView` que carrega a interface a partir dos arquivos internos do APK, no endereço `https://app.local/`. O próprio app responde a esse endereço, por isso não há acesso à internet. |
| `StickerBridge` | Expõe ao JavaScript as operações de criar, editar e apagar pacotes e figurinhas. |
| `PackStore` | Armazena os pacotes no armazenamento interno do app e aplica as regras do WhatsApp: figurinhas de 512×512 com até 100 KB, ícone do pacote de 96×96 com até 50 KB, de 3 a 30 figurinhas, de 1 a 3 emojis, título e autor com até 128 caracteres. Não depende de classes do Android, o que permite testá-lo na JVM. |
| `StickerProvider` | `ContentProvider` consultado pelo WhatsApp para ler os pacotes. Segue a mesma interface do aplicativo de exemplo do repositório `WhatsApp/stickers`. |

## Compilação

O build usa scripts próprios, sem Gradle e sem Android Studio. Os scripts atuais são para Windows.

### Requisitos

- Git Bash
- JDK 17 em `C:\Program Files\Java\jdk-17`, ou outro caminho definido na variável `JAVA_HOME`
- Cerca de 150 MB livres para as ferramentas do Android SDK

### Passos

```sh
bash android/setup.sh   # uma vez: baixa android.jar e build-tools para ~/android-min
bash android/build.sh   # gera android/build/simple-sticker-maker.apk
```

O `setup.sh` baixa apenas a plataforma Android 15 (`android.jar`) e o build-tools 35.0.1. Para usar outro diretório, defina a variável `ANDROID_MIN`.

O `build.sh` executa seis etapas:

1. Copia os arquivos da interface (`index.html`, `style.css`, `*.js`, `vendor/`) para o APK.
2. Compila os recursos (ícone, nome do app e manifest) com o `aapt2`.
3. Compila o código Java com o `javac`.
4. Converte as classes para o formato DEX com o `d8`.
5. Alinha o APK com o `zipalign`.
6. Assina o APK com o `apksigner`.

Compatível com Android 7.0 (API 24) ou superior. API alvo: 34.

### Chave de assinatura

Na primeira compilação, o `build.sh` cria a chave de assinatura em `~/android-min/sticker-zap.jks`. Guarde esse arquivo: sem ele, uma nova versão não pode ser instalada sobre a anterior, e seria necessário desinstalar o app, o que apaga os pacotes salvos. Arquivos `.jks` estão no `.gitignore`.

## Desenvolvimento

| Alteração | Arquivo |
| --- | --- |
| Telas e textos da interface | `index.html` |
| Cores e layout | `style.css` |
| Enquadramento, gestos e exportação | `app.js` |
| Tela de recorte | `crop.js` |
| Telas de pacotes (somente no app) | `packs.js` |
| Codificação WebP | `export.js` |
| Nome do app | `android/res/values/strings.xml` |
| Ícone do app | `android/res/drawable/ic_bg.xml` (fundo) e `ic_fg.xml` (figura) |
| Versão e configurações do app | `android/AndroidManifest.xml` |
| Código nativo | `android/src/br/com/stickerzap/` |

Para testar alterações na interface sem gerar o APK, sirva a pasta do projeto localmente e abra no navegador:

```sh
python -m http.server 8000   # http://localhost:8000
```

Para testar o codificador WebAssembly em um navegador que gera WebP nativamente, adicione `?forceWasm` ao endereço.

Antes de distribuir uma nova versão, incremente `android:versionCode` em `android/AndroidManifest.xml`.

O identificador do app (`br.com.stickerzap`) não deve ser alterado. O Android trata um identificador diferente como outro aplicativo, e os pacotes já salvos não seriam migrados.

## Testes

Os testes do `PackStore` rodam na JVM, sem aparelho:

```sh
javac -encoding UTF-8 -d /tmp/pst android/src/br/com/stickerzap/PackStore.java android/test/PackStoreTest.java
java -cp /tmp/pst br.com.stickerzap.PackStoreTest <webp-512-alpha> <png-96> <webp-512-lossy> <webp-512-lossless>
```

Argumentos, em ordem: uma figurinha WebP de 512×512 com transparência, um PNG de 96×96, uma figurinha WebP com compressão com perdas e uma sem perdas.

## Publicação do site

O editor pode ser publicado no GitHub Pages em **Settings → Pages → Deploy from a branch → `main` / `(root)`**.

## Estrutura

```
index.html, style.css    interface (compartilhada entre o site e o app)
app.js                   carregamento, enquadramento e exportação
crop.js                  tela de recorte
packs.js                 telas de pacotes (somente no app)
export.js                codificação WebP
vendor/webp/             codificador WebP em WebAssembly (@jsquash/webp, Apache-2.0)
docs/icon.svg            ícone do app
android/
  AndroidManifest.xml    configuração do app
  setup.sh               download das ferramentas do Android SDK
  build.sh               geração do APK
  res/                   ícone e nome do app
  src/                   código Java
  test/                  testes do PackStore
```

## Referências

- Documentação do Android para desenvolvedores: `WebView`, `ContentProvider`, ícones adaptativos e ferramentas de linha de comando do SDK.
- Repositório `WhatsApp/stickers`: formato, regras de validação e aplicativo de exemplo para pacotes de figurinhas.
