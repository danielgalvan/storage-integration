# Execução local em desenvolvimento

Use JDK 21 e Node.js 22.13 ou posterior da série 22. Na pasta frontend execute `npm ci` na primeira instalação. O Windows pode usar `npm.cmd`. Os comandos para iniciar os serviços ficam no [README](../README.md).

## Arquivos externos

No perfil `dev` use `~/.tasy-storage/dev/` no Linux ou `$HOME\.tasy-storage\dev` no PowerShell. Guarde os arquivos com permissão restrita ao proprietário. Na máquina já preparada, mantenha os arquivos existentes.

| Modelo no Git | Arquivo externo | Uso |
| --- | --- | --- |
| [tasy-credentials.example.yml](../config/tasy-credentials.example.yml) | `tasy-credentials.yml` | Cadastro de `integracoes` e senha do Tasy |
| [tasy-connection.example.yml](../config/tasy-connection.example.yml) | `tasy-connection.yml` | Endereço e ativação do ambiente |
| [integrations.example.yml](../config/integrations.example.yml) | `integrations.yml` | Hashes das chaves, permissões e destinos dos consumidores |
| [oracle.example.env](../config/oracle.example.env) | `oracle.env` | Conexão com a OPS_Projetos para busca de Storage e vínculo |
| Arquivo opcional, sem modelo | `api-key.txt` | Chave original do consumidor de testes para preenchimento local |

1. Em uma instalação nova, copie os modelos para o diretório externo com os nomes da tabela. Use `node config/generate-key.mjs` em um terminal privado por consumidor. Guarde a chave original em local seguro. Cadastre apenas o hash hexadecimal no YAML e habilite o consumidor. Ajuste permissões, contexto e prefixo. As mudanças em `integrations.yml` requerem reinício do backend.
2. Para `OPS_Projetos`, use `username: integracoes` e preencha `password` somente na cópia externa. No arquivo de conexão, ajuste a URL HTTPS do ambiente terminando em `/TasyAppServer` e habilite o Tasy. Também é possível definir `TASY_ENABLED=true` e `TASY_BASE_URL`. Reinicie o backend após alterar a conexão. Use uma instalação por ambiente. Deixe o destino sem confirmação até [homologar o fluxo](integracao-tasy.md).
3. Ajuste `TASY_REFRESH_ACTIVE_FEATURE_CODE`, `TASY_REFRESH_FEATURE_CODE` e `TASY_REFRESH_FEATURE_ROUTE` conforme captura autorizada. Os campos da máquina e o fuso estão em [application.yml](../backend/src/main/resources/application.yml). A senha é relida no próximo login. Planeje a troca manual antes da validade de até 180 dias.
4. Para sobrescrever caminhos, limites, CORS e tempos use `INTEGRATIONS_FILE`, `TASY_CREDENTIALS_FILE`, `MAX_FILE_BYTES`, `CONCURRENT_UPLOADS`, `CORS_ORIGINS`, `TASY_TIMEOUT_SECONDS` e `TASY_FALLBACK_TTL_SECONDS`. Use origens completas separadas por vírgula. Não exponha a interface de testes ou o Swagger à internet.

No Windows, [iniciar-api.bat](../iniciar-api.bat) chama [scripts/iniciar-dev.mjs](../scripts/iniciar-dev.mjs), usa o Node 22 local do projeto quando disponível e abre `http://127.0.0.1:5175/` no navegador padrão. O atalho define `VITE_API_URL` com a URL do backend ao iniciar o Vite. Se mudar `FRONTEND_PORT`, inclua a nova origem em `CORS_ORIGINS` antes de iniciar a API.

Na execução manual, defina `VITE_API_URL=http://127.0.0.1:8082` em `frontend/.env.development.local`. Nunca coloque credenciais em variáveis do Vite.

## Preenchimento da chave de testes

Salve apenas a API Key de testes, em uma linha, em `~/.tasy-storage/dev/api-key.txt`. No Windows, o caminho é `%USERPROFILE%\.tasy-storage\dev\api-key.txt`. O arquivo contém a chave original de 43 caracteres. Mantenha o hash correspondente em `integrations.yml`. Use uma chave exclusiva de testes e restrinja a leitura do arquivo ao seu usuário.

O Vite lê esse arquivo quando a tela abre em desenvolvimento local e a URL da API também aponta para a máquina local. A chave fica em memória no navegador e pode ser visualizada pelo usuário da tela. Ao editar a URL, a interface limpa a chave. Recarregue a página para reler o arquivo. Se o arquivo estiver ausente ou inválido, digite a chave manualmente. O build de produção e o modo de prévia não incluem esse recurso.

Use **Testar conexão** e depois **Testar sessão Tasy**. Se a API retornar `TASY_CREDENTIALS_UNAVAILABLE`, verifique o caminho, a sintaxe YAML e os dois campos de credenciais. Em caso de recusa, confira o cadastro de `integracoes` antes de tentar novamente.

Execute `.\mvnw.cmd verify` ou `sh mvnw verify` em backend e `npm test` e `npm run build` em frontend. Os testes usam um servidor HTTP local e credenciais fictícias.

## Consulta de Storage

Configure as cinco variáveis `ORACLE_OPS_PROJETOS_*` do modelo no ambiente da API ou aponte `STORAGE_ORACLE_FILE` para um arquivo externo com essas chaves. No perfil dev, também é possível definir `storage.oracle-file` com o caminho absoluto no arquivo externo `tasy-connection.yml`. As variáveis do processo têm prioridade. Use uma conta com permissão de leitura nas tabelas Tasy e acesso às definições de colunas e restrições em `ALL_*`. O usuário técnico do AppServer vem de `tasy-credentials.yml`.

Com a VPN ativa, clique em **Buscar Storage**. Erros de configuração ou conectividade do Oracle retornam HTTP 503. Se o banco rejeitar a consulta, a API retorna HTTP 502. A consulta usa o [SQL do backend](../backend/src/main/resources/consultar-storage.sql) em cada requisição.

## Consumidor Oracle

A procedure tem como alvo Oracle 19c com JSON nativo. Requer permissão de execução em UTL_HTTP e ACL de rede para o usuário invocador, host e porta HTTPS específicos. Verifique DNS, rota e firewall no servidor Oracle, a cadeia de certificados e a leitura da Wallet de auto-login pela conta de serviço. A Wallet precisa estar no servidor do banco.

O nome `TASY_STORAGE_CTX` é uma convenção proposta. O DBA deve integrar um pacote confiável ao mecanismo de configuração e cofre já aprovado ou adaptar as três leituras de `sys_context`. Inicialize, na mesma sessão, `UPLOAD_URL` com a URL HTTPS completa incluindo `/api/v1/storage/upload`, `API_KEY` com a chave do consumidor e `WALLET_PATH` com `file:/caminho/da/wallet`. Restrinja a sessão ao consumidor, proteja a chave e limpe o contexto ao devolver a conexão ao pool. Não use uma chave fixa no código.

A procedure mantém o envio independente por padrão. Para [incluir um anexo vinculado](integracao-tasy.md#anexos-vinculados), passe `cd_painel_p => null`, `ie_persistir_p => 'S'` e `vl_fk_p` com o identificador do registro pai. Use `ds_campos_p` para o objeto JSON dos campos adicionais quando exigido pela visão. A procedure deriva a rota `/attachments` da URL validada. A inclusão ocorre na sessão HTTP do Tasy e um rollback do consumidor Oracle não desfaz essa gravação.

O CLOB é serializado por [JSON_OBJECT](https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/JSON_OBJECT.html) em BLOB AL32UTF8, enviado em blocos de até 32767 bytes com [UTL_HTTP](https://docs.oracle.com/en/database/oracle/oracle-database/19/arpls/UTL_HTTP.html). A transferência tem timeout de 200 segundos. O retorno é lido até o fim e os LOBs temporários são liberados. O chamador controla a transação. A procedure não foi instalada em ambiente real. Para homologar, compile em ambiente autorizado, confira `show errors procedure enviar_arquivo_storage` e teste o exemplo e um arquivo acima de 32 KB.
