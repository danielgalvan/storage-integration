# Integração com o Tasy

## Evidências do projeto Java auditoria

O cliente usa uma URL por ambiente, incluindo `/TasyAppServer`. As rotas abaixo são relativas a essa base.

- `TasyAuthClient.login` envia JSON a `POST /resources/public/security/oauth` com username, password, computerName, osUsername, scope, timezone e ipMachine. Retém access_token, refresh_token, pares de Set-Cookie e xsrf-token.
- `TasyAuthClient.refresh` envia refreshToken e accessToken a `POST /resources/public/security/oauth/refresh`, com Origin, Referer, contexto funcional, cookies da sessão, Authorization no cookie com `BEARER+` e, se disponível, crsftoken e xsrf-token. A renovação pode atualizar cookies e preservar o refresh_token anterior.
- `TasyAttachmentClient.upload` envia apenas a parte `file` via `POST /resources/files`, com filename, MIME, Authorization BEARER, Origin, Referer e cookies. No fluxo de ocorrência acrescenta `feature-code`. O retorno lido é uma string JSON, o primeiro elemento de uma lista ou o campo `file` ou `stored`. O esquema observado é `tasy-storage://`.
- `addAnalysisFile` chama antes `/resources/schematic/{route}/dbpanels/{panelCode}/new-record?view-code={viewCode}`. Em seguida faz upload e chama `persist` no mesmo painel com a URI no atributo do registro e em `attachedFile`. A rota, o painel, a visão, a tabela e os códigos funcionais pertencem ao fluxo de negócio. O critério aparece na consulta de registros. Esses campos não foram observados como parâmetros do multipart.
- `AuditAttachmentService` consulta anexos já vinculados no Oracle. `OccurrenceAttachmentService` passa a URI do upload para uma rotina PL/SQL, confirma a transação e tenta excluir o arquivo se ocorrer falha. A V1 não reproduz essas operações.

## Decisão e homologação

A referência comprova o formato da URI, mas deixa em aberto a escolha do storage físico, a retenção sem registro, a natureza temporária do upload e eventual promoção no persist. A API usa visão, painel e atributo para resolver uma combinação autorizada localmente. Somente `feature-code` opcional segue para o multipart.

1. Obter autorização para homologação com arquivo sintético. Confirmar a situação do usuário técnico e o contexto de renovação, que pode divergir do contexto do arquivo.
2. Capturar o fluxo real com tokens, cookies e conteúdo removidos. Conferir headers, expiração, respostas de senha expirada e usuário bloqueado. A referência agrupa erros. A V1 só distingue mensagens explícitas e usa erro genérico nos demais casos.
3. Comparar a URI inicial ao caminho vinculado, verificar a retenção após encerrar a sessão e após a limpeza de temporários. Solicitar ao responsável pelo Tasy a confirmação do armazenamento independente para cada contexto e prefixo.
4. Somente após essa confirmação, ajustar `path-prefix` e `standalone-confirmed`. O prefixo termina em barra. Se a operação depender de persistência de negócio, manter desativada. A V1 não inventa uma etapa de finalização.
5. Validar tamanho, caracteres acentuados, renovação e concorrência. Um retorno inesperado após o POST exige conciliação antes de qualquer reenvio. Não há repetição automática do upload.

Se o consumidor desfizer sua transação após o upload, o arquivo poderá ficar órfão. O responsável pela integração deve definir reconciliação e limpeza com a equipe de Storage.
