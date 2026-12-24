# Execução local em desenvolvimento

Use JDK 21 e Node.js 22.13 ou posterior da série 22. Na pasta frontend execute `npm ci` na primeira instalação. O Windows pode usar `npm.cmd`. Os comandos para iniciar os serviços ficam no [README](../README.md).

## Arquivos externos

No perfil `dev` use `~/.tasy-storage/dev/` no Linux ou `$HOME\.tasy-storage\dev` no PowerShell. Guarde os arquivos com permissão restrita ao proprietário. Na máquina já preparada, mantenha os arquivos existentes.

1. Em uma instalação nova, copie os dois modelos de `config/`, removendo `.example` dos nomes. Use `node config/generate-key.mjs` em um terminal privado por consumidor. Guarde a chave original em local seguro. Cadastre apenas o hash hexadecimal no YAML e habilite o consumidor. Ajuste permissões, contexto e prefixo. As mudanças em `integrations.yml` requerem reinício do backend.
2. Deixe o destino sem confirmação até [homologar o fluxo](integracao-tasy.md). No perfil dev o Tasy está desativado por padrão. Para uma futura instalação autorizada configure `TASY_ENABLED=true`, `TASY_BASE_URL` com HTTPS terminando em `/TasyAppServer` e o YAML técnico com usuário e senha válidos. Use uma instalação por ambiente.
3. Ajuste `TASY_REFRESH_ACTIVE_FEATURE_CODE`, `TASY_REFRESH_FEATURE_CODE` e `TASY_REFRESH_FEATURE_ROUTE` conforme captura autorizada. Os campos da máquina e o fuso estão em [application.yml](../backend/src/main/resources/application.yml). A senha é relida no próximo login. Planeje a troca manual antes da validade de até 180 dias.
4. Para sobrescrever caminhos, limites, CORS e tempos use `INTEGRATIONS_FILE`, `TASY_CREDENTIALS_FILE`, `MAX_FILE_BYTES`, `CONCURRENT_UPLOADS`, `CORS_ORIGINS`, `TASY_TIMEOUT_SECONDS` e `TASY_FALLBACK_TTL_SECONDS`. Use origens completas separadas por vírgula. Não exponha a interface de testes ou o Swagger à internet.

Execute `.\mvnw.cmd verify` ou `sh mvnw verify` em backend e `npm test` e `npm run build` em frontend. Os testes usam um servidor HTTP local e credenciais fictícias.

## Consumidor Oracle

A procedure tem como alvo Oracle 19c com JSON nativo. Requer permissão de execução em UTL_HTTP e ACL de rede para o usuário invocador, host e porta HTTPS específicos. Verifique DNS, rota e firewall no servidor Oracle, a cadeia de certificados e a leitura da Wallet de auto-login pela conta de serviço. A Wallet precisa estar no servidor do banco.

O nome `TASY_STORAGE_CTX` é uma convenção proposta. O DBA deve integrar um pacote confiável ao mecanismo de configuração e cofre já aprovado ou adaptar as três leituras de `sys_context`. Inicialize, na mesma sessão, `UPLOAD_URL` com a URL HTTPS completa incluindo `/api/v1/storage/upload`, `API_KEY` com a chave do consumidor e `WALLET_PATH` com `file:/caminho/da/wallet`. Restrinja a sessão ao consumidor, proteja a chave e limpe o contexto ao devolver a conexão ao pool. Não use uma chave fixa no código.

O CLOB é serializado por [JSON_OBJECT](https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/JSON_OBJECT.html) em BLOB AL32UTF8, enviado em blocos de até 32767 bytes com [UTL_HTTP](https://docs.oracle.com/en/database/oracle/oracle-database/19/arpls/UTL_HTTP.html). A transferência tem timeout de 200 segundos. O retorno é lido até o fim e os LOBs temporários são liberados. O chamador controla a transação. A procedure não foi instalada em ambiente real. Para homologar, compile em ambiente autorizado, confira `show errors procedure enviar_arquivo_storage` e teste o exemplo e um arquivo acima de 32 KB.
