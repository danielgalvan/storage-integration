# Arquitetura da V1

O cliente HTTP ou PL/SQL usa uma API Key individual. Em `OPS_Projetos`, somente o backend lê as credenciais do usuário técnico `integracoes` e mantém a sessão do Tasy em memória. A interface é opcional e mantém o documento e a API Key em memória. A prévia de PDF desenha a primeira página em canvas. O cliente permite imagens raster e texto UTF-8, sem executar HTML.

1. Spring Security autentica a chave por SHA-256 de um segredo aleatório de 32 bytes e compara os hashes com `MessageDigest.isEqual`. A API exige listas de permissões e uma correspondência exata com o destino. Painel ausente requer lista de painéis vazia ou ausente e destino sem painel.
2. São aceitos Base64 padrão com padding quando necessário, CR/LF e prefixo Data URI compatível. A validação confere nome, extensão, tipo e assinatura de PDF, PNG, JPEG, GIF e WebP ou texto UTF-8 de TXT. A inspeção de assinatura não é uma análise antimalware.
3. O limite inicial é 20 MiB decodificados, cerca de 26,7 MiB em Base64. O JSON tem limite de 1,5 vezes o tamanho máximo mais 8192 bytes. Há dois envios simultâneos por processo. O terceiro recebe 503. Dimensione heap e proxy considerando JSON, string, Base64 e binário simultâneos. Os arquivos ficam em memória.
4. O gerenciador sincroniza login e renovação, reutiliza a sessão até perto do vencimento indicado por `expires_in` e usa 60 segundos quando ausente. O login relê o YAML. Credenciais recusadas são suspensas até alteração do conteúdo ou reinício. Falhas transitórias de autenticação geram uma pausa de 30 segundos. Um 401 no envio marca a sessão para renovação na próxima requisição.
5. O envio por `/upload` exige autorização explícita para armazenamento independente e uma URI de retorno dentro do prefixo homologado. O sucesso inclui requestId, storagePath, fileName, contentType, size em bytes e processingTimeMs. Erros trazem requestId, errorCode, message e processingTimeMs.
6. Em `/lookup` e `/attachments`, a API resolve o painel consultando o Oracle por visão e atributo a cada requisição e verifica a permissão do consumidor para esse painel. A [inclusão vinculada](integracao-tasy.md#anexos-vinculados) requer permissão adicional de escrita e retorna também a sequência do registro confirmado.

| HTTP | Resultado |
| --- | --- |
| 200 | Caminho confirmado |
| 400, 413, 415 | Conteúdo inválido, limite excedido ou formato incompatível |
| 401, 403, 422 | Chave inválida, permissão negada ou contexto inválido |
| 500, 502, 503, 504 | Erro interno, falha do Tasy ou destino incerto, indisponibilidade ou timeout |

O log da API correlaciona identificador, horário, integração, contexto, tipo, tamanho, tempo, status e código de erro quando disponíveis. Não habilite logs de corpo e cabeçalhos no proxy. O Tasy persiste os vínculos solicitados em `/attachments`. A API mantém a sessão em memória.
