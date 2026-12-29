# Integração com o Tasy

## Conta técnica de OPS_Projetos

O backend lê o cadastro de `integracoes` em `tasy-credentials.yml` a cada novo login. A [configuração de desenvolvimento](instalacao.md) mantém esse arquivo fora do Git. O teste de conexão consulta o endereço público `/resources/public/system/info`. O teste de sessão obtém ou reutiliza uma sessão autenticada sem gravar arquivos.

## Anexos vinculados

Em **Buscar Storage**, informe visão e atributo. O painel é o código interno da tela usado para preparar e salvar o registro. A API resolve esse código no Oracle da OPS_Projetos em cada requisição. A busca usa a API Key do consumidor e verifica a sessão técnica de `integracoes`. Uma sessão válida indica que o usuário conseguiu autenticar. A permissão de inclusão depende também das regras locais e dos acessos do usuário no painel.

### Consulta por visão e atributo

1. Configure a [conexão de leitura](instalacao.md#consulta-de-storage). O [SQL da API](../backend/src/main/resources/consultar-storage.sql) recebe o código da visão e o atributo como parâmetros JDBC. A tabela vem de `TABELA_VISAO` e o destino de `TABELA_VISAO_ATRIBUTO.DS_VALORES`. A consulta verifica a existência de Storage ativo com caminho gravável.
2. Em [integrations.yml](../config/integrations.example.yml), libere a visão, o painel e o atributo para o consumidor. Em `attachments`, selecione a FK por `fk-attribute` quando houver várias e liste em `additional-fields` os demais campos permitidos, incluindo as outras FKs obrigatórias. Se a visão corresponder a vários painéis, defina `panel-code` na regra. A configuração exige um único painel por visão e atributo.
3. Use `writers: []` para consulta. Para autorizar inclusão em homologação, informe em `writers` o nome do consumidor da API que pode criar registros naquele destino. Reinicie a API após editar as regras. A tela pede confirmação antes de salvar. O controle de escrita vale também para chamadas HTTP diretas.

### Chamadas com X-API-Key

Envie `POST /api/v1/storage/lookup` com JSON usando os campos abaixo.

```json
{"viewCode":10025465,"attribute":"DS_ARQUIVO"}
```

`storageName` vem do Oracle e `source` retorna `ORACLE`. A resposta inclui `panelCode`, `tableName`, `fkAttribute`, `additionalFields`, `tasyUser`, `authenticated` e `canPersist`. Em indisponibilidade ou timeout do Tasy, a consulta pode retornar HTTP 200 com os dois indicadores em `false`.

Para criar um vínculo, envie `POST /api/v1/storage/attachments` com o valor da chave pai em `fk`. Preserve os zeros à esquerda de chaves textuais. O exemplo usa valores fictícios que devem ser substituídos por identificadores válidos de homologação.

```json
{
  "viewCode": 10025465,
  "attribute": "DS_ARQUIVO",
  "fk": "0000000001",
  "additionalFields": {"NR_SEQ_DOCUMENTO": 1, "DS_TITULO": "Teste"},
  "fileName": "teste.txt",
  "contentType": "text/plain",
  "base64": "VGVzdGU="
}
```

Para a visão de análise da Auditoria, informe a sequência da análise em `fk` e omita `additionalFields`. O servidor prepara o registro com `new-record`, envia o arquivo por `/resources/files`, executa `persist` com o atributo e `attachedFile` e relê o vínculo por `datasource`. O sucesso exige a sequência, a FK, os campos enviados e a URI definitiva do Storage previsto. Em `TASY_PERSIST_UNCONFIRMED`, consulte o vínculo no Tasy antes de reenviar. Uma falha de releitura pode ocorrer depois da inclusão.

## Evidências do projeto Java auditoria

O cliente usa uma URL por ambiente, incluindo `/TasyAppServer`. As rotas abaixo são relativas a essa base.

- `TasyAuthClient.login` envia JSON a `POST /resources/public/security/oauth` com username, password, computerName, osUsername, scope, timezone e ipMachine. Retém access_token, refresh_token, pares de Set-Cookie e xsrf-token.
- `TasyAuthClient.refresh` envia refreshToken e accessToken a `POST /resources/public/security/oauth/refresh`, com Origin, Referer, contexto funcional, cookies da sessão, Authorization no cookie com `BEARER+` e, se disponível, crsftoken e xsrf-token. A renovação pode atualizar cookies e preservar o refresh_token anterior.
- `TasyAttachmentClient.upload` envia apenas a parte `file` via `POST /resources/files`, com filename, MIME, Authorization BEARER, Origin, Referer e cookies. No fluxo de ocorrência acrescenta `feature-code`. O retorno lido é uma string JSON, o primeiro elemento de uma lista ou o campo `file` ou `stored`. O esquema observado é `tasy-storage://`.
- `addAnalysisFile` chama antes `/resources/schematic/{route}/dbpanels/{panelCode}/new-record?view-code={viewCode}`. Em seguida faz upload e chama `persist` no mesmo painel com a URI no atributo do registro e em `attachedFile`. A rota, o painel, a visão, a tabela e os códigos funcionais pertencem ao fluxo de negócio. O critério aparece na consulta de registros. Esses campos não foram observados como parâmetros do multipart.
- `AuditAttachmentService` consulta anexos já vinculados no Oracle. `OccurrenceAttachmentService` passa a URI do upload para uma rotina PL/SQL, confirma a transação e tenta excluir o arquivo se ocorrer falha. A API usa o fluxo de painel da análise para os anexos vinculados.

## Teste direto na OPS_Projetos em 26/12/2026

**O upload direto foi para o Storage `TEMP`.** A conta `integracoes` enviou uma única vez um TXT sintético de 70 bytes por `POST /resources/files`, como parte multipart `file` de tipo `text/plain`. O teste não incluiu `feature-code`, `new-record`, `persist` ou gravação em tabela de negócio.

| Verificação | Resultado |
| --- | --- |
| Upload | HTTP 200 com uma lista JSON de uma URI `tasy-storage://` |
| Leitura da URI original na sessão de envio | HTTP 200 e os mesmos 70 bytes, conferidos byte a byte |
| Leitura da mesma URI após nova autenticação, com token diferente | HTTP 404 cerca de quatro segundos após o envio |
| Consulta somente de leitura por `CD_UUID` em `TASY.FILE_STORAGE_PATH` | Uma correspondência com `NM_STORAGE = TEMP` e `IE_DRIVER = local` |

O cadastro do UUID confirma o destino temporário. O 404 indica indisponibilidade na segunda sessão. O teste não determina quando ocorreu a limpeza física, nem se a nova sessão foi a causa da indisponibilidade. A verificação foi pontual, fora da API. A consulta atual de metadados usa JDBC.

## Visão `10025465` e campo `DS_ARQUIVO` na OPS_Projetos em 28/12/2026

**O campo aponta para `PERSON_FILES`. O envio direto com a função da visão continuou em `TEMP`.** A consulta de metadados em modo somente leitura identificou o painel `10012985` (`PessoaDocumentacaoWDBP`), a função `32` (Cadastro Simplificado de Pessoas) e a rota `/corpesfb`.

| Verificação | Resultado |
| --- | --- |
| Configuração do campo | Em `TASY.TABELA_VISAO_ATRIBUTO`, a visão `10025465` e o atributo `DS_ARQUIVO` têm `IE_COMPONENTE = sf` e `DS_VALORES = PERSON_FILES`. O Storage está ativo. |
| Formato já gravado | As 49 URIs com esquema `tasy-storage://` em `PESSOA_DOCUMENTACAO.DS_ARQUIVO` seguem o formato `tasy-storage://PERSON_FILES.<UUID>/…`. A contagem agregada abrange a tabela, sem identificar a visão de origem de cada registro. |
| Envio direto com `integracoes` | Um único `POST /resources/files` com `feature-code: 32` e a parte `file` contendo um TXT sintético de 70 bytes retornou HTTP 200. O UUID da URI corresponde a `TEMP` em `TASY.FILE_STORAGE_PATH`. |
| Leitura da URI recebida | HTTP 200 com conteúdo idêntico na sessão de envio. HTTP 404 com outro token cerca de cinco segundos depois. |
| Frontend local | A API recebeu painel, visão e atributo corretos. A chave `TESTES` não autorizava essa combinação e a API respondeu HTTP 403 `ACCESS_DENIED` antes de contatar o Tasy. |
| API isolada, sem acesso ao Tasy | Com a combinação autorizada somente no teste e `standalone-confirmed: false`, a API respondeu HTTP 502 `STORAGE_DESTINATION_UNCONFIRMED` sem devolver `storagePath`. |

O multipart observado permite informar a função. Não há evidência de que receba visão, painel ou atributo. O teste direto não executou `new-record` nem `persist` e não vinculou um documento a uma pessoa. Para confirmar como o Tasy transfere o arquivo para `PERSON_FILES`, falta observar a operação de salvamento dessa tela em homologação e verificar se ela admite finalização independente.

**Compatibilidade da URI.** Um teste local com UUIDs fictícios mostrou que `IntegrationRegistry` recusa o sublinhado de `PERSON_FILES` no prefixo e que `StorageClient` exige `URI.getHost()`, que retorna `null` nesse formato. Antes de habilitar esse destino, será necessário validar a autoridade do esquema `tasy-storage` conforme o formato homologado, preservando a exigência de prefixo exato e as verificações do caminho.

## Comparação dos fluxos de inclusão de anexos em 28/12/2026

O passo que distingue os fluxos é o tratamento da URI **depois do upload**. Os projetos `auditoria` (Java) e `auditoria-retrospectiva` (Python) usam as mesmas etapas de negócio. Os módulos de anexos do projeto `art` coincidem com os da versão Python.

| Fluxo | Preparação | Envio | O que acontece com a URI | Como verifica o resultado |
| --- | --- | --- | --- | --- |
| Análise nas auditorias | `new-record` no painel, com `NR_SEQ_ANALISE`. Valida a sequência e o vínculo recebidos. | `POST /resources/files` | Chama `POST …/persist?view-code=95507` com `acao=INSERT`, `registro.DS_ARQUIVO` e `attachedFile.DS_ARQUIVO`. | Relê os anexos da análise no Oracle e procura a sequência criada. |
| Ocorrência nas auditorias | Valida o arquivo e a data, sem `new-record`. | `POST /resources/files` com `feature-code: 1306` | Passa a URI a `INTERFACE_CADASTRO_OCORRENCIA_PCK.SALVAR_ANEXO` e confirma a transação. | Relê os anexos da ocorrência e procura a sequência criada. |
| Componente de arquivo do Tasy HTML5 | Associa o campo do registro a `attachedFile[atributo]`. | `POST /resources/files` com a parte `file` | Ao salvar o painel, envia o registro e `attachedFile` juntos em `POST …/persist` para inclusão ou `PUT …/update` para alteração. | Fluxo identificado no cliente HTML5. O salvamento da visão de pessoas não foi executado. |
| API V1 | Autoriza visão, painel e atributo. Bloqueia destinos sem confirmação de uso independente. | Para destinos habilitados, `POST /resources/files` com `feature-code` opcional. | Verifica o prefixo e a sintaxe da própria URI recebida. Não chama o painel nem uma rotina de negócio. | Não retorna uma URI temporária como sucesso para este contexto. |

Na análise, Java e Python preenchem `file` e `stored` com a mesma URI do upload, `attribute` com `DS_ARQUIVO` e `saveOnBase` com `false`. O cliente HTML5 define esse último indicador pelo tipo do atributo. Para `VARCHAR2`, o valor é falso. Ele não confirma a transferência do arquivo. O Java aplica os cabeçalhos funcionais do painel ao `new-record` e ao `persist`. O Python também os envia no multipart da análise (`active-feature-code: 1284`, `feature-code: 1365`, `feature-route: corplsam`).

Na ocorrência, conferimos também o pacote instalado na OPS_Projetos. Ele delega a `INTERFACE_CAD_OCOR_ANEXOS_PCK.SALVAR_ANEXO`, que valida a URI e a insere em `DS_ANEXO` após remover espaços externos. Não há chamada de transferência nessa rotina. Encontrar o registro após o commit confirma o vínculo, mas não testa a disponibilidade do arquivo em uma sessão nova.

**Verificações sem gravação de negócio.** O teste com o multipart de ocorrência do Java retornou HTTP 200, URI de `TEMP` e os mesmos 47 bytes sintéticos na leitura. Em um teste separado sobre esse mesmo arquivo, a operação opcional de renomeação do componente HTML5 respondeu HTTP 500. Nenhuma das auditorias chama `rename` para concluir o envio. Não houve repetição nem vínculo do identificador de teste nas três tabelas. A consulta `obtain-metadata` para a visão de pessoas retornou HTTP 403 com `integracoes`. Não executamos `new-record`, `persist`, `update` nem `SALVAR_ANEXO`.

**Conclusão.** A inclusão de anexo na análise entrega a URI ao servidor junto com o pedido de gravação. Esse é o ponto a investigar no servidor para identificar a transferência física. Nenhum dos clientes analisados demonstrou uma chamada independente que finalize o upload sem gravar um registro. Os triggers de `PESSOA_DOCUMENTACAO` consultados não mostraram transferência de arquivo. A referência a `DS_ARQUIVO` encontrada registra uma alteração em log.

## Captura da tela Documentação em 28/12/2026

O HAR da OPS_Projetos registrou cinco requisições HTTP 200. A captura começa na inclusão de um documento e termina na seleção do PDF. O navegador enviou os cabeçalhos `active-feature-code: 32`, `feature-code: 32` e `feature-route: corpesfb` nas quatro chamadas ao servidor de aplicação. O HAR original contém dados de sessão e de cadastro e deve permanecer fora do repositório.

| Horário local | Requisição | Evidência |
| --- | --- | --- |
| 08:44:35.493 | `POST …/dbpanels/10012985/new-record?view-code=10025465` | A ação `NEW_RECORD` preparou `PESSOA_DOCUMENTACAO` e devolveu `dados.registro.NR_SEQUENCIA`, sem `DS_ARQUIVO`. A contagem posterior por essa sequência retornou zero linhas na tabela. |
| 08:44:35.566 | `POST …/dbpanels/10012985/apply-customization?view-code=10025465` | Enviou o registro preparado com a mesma sequência e recebeu uma lista vazia em `dados`. |
| 08:44:35.609 | `POST /resources/service/WInfo/getTexts` | Consultou textos da interface. |
| 08:44:49.226 | `GET /resources/files/downtime/message` | A pilha do navegador aponta para `onchange` e `setFiles`. A chamada consultou uma mensagem e não enviou o PDF. |
| 08:44:49.231 | `GET` do ícone de lixeira | Carregou um SVG da interface. |

**Quando o envio começa.** No `/scripts/index.js` desta versão, `setFiles` marca o campo como alterado e mantém `uploading` e `uploaded` falsos. Durante o salvamento, `validateAttachedFiles()` chama `send()` para os campos de arquivo alterados e aguarda o resultado antes de chamar `save()`. Para um arquivo local, `send()` passa por `addFile()` e pelo upload multipart. O retorno alimenta `file` e `stored` em `attachedFile`.

Assim como na inclusão de anexos de análise das auditorias, o código prevê preparação, envio e persistência em etapas distintas. O HAR confirmou apenas a preparação e a seleção. Não há `POST /resources/files`, `attachedFile`, URI `tasy-storage://`, `persist` ou `update` nessa captura. Ela não demonstra transferência para o destino final. Acionar **Salvar** pode gravar o registro de negócio.

## Rastreamento SQL do TasyAppServer em 28/12/2026

**O valor de `DS_ARQUIVO` já continha `tasy-storage://PERSON_FILES.<UUID>/…` na entrada do `INSERT`.** O rastreamento do AppServer na OPS_Projetos corresponde a uma inclusão posterior à captura HAR das 08:44. A grade exibia 38 arquivos. A sequência relevante abaixo segue a ordem da grade, da entrada mais antiga para a mais recente. O horário exibido tem precisão de segundos.

| Horário | Operação | Evidência |
| --- | --- | --- |
| 08:50:36 | `SQL_PESSOA_DOCUMENTACAO_NEXTVAL` | Obtenção da sequência para o documento. |
| 08:50:55 | `SQL_STORAGE_PATH_NAMED` (1 ms) | Consulta a `FILE_STORAGE_PATH` com `NM_STORAGE = TEMP` e `IE_WRITABLE = 'S'`. |
| 08:50:55 | `OBTER_PARAMETROS_USUARIO` (63 ms) | Consulta de parâmetros entre as duas buscas de caminho. |
| 08:50:55 | `SQL_STORAGE_PATH_NAMED` (7 ms) | Mesma consulta com `NM_STORAGE = PERSON_FILES`. Ambas consideram usuário, empresa, estabelecimento, perfil e setor. |
| 08:50:55 | `SQL_BUCKET_BY_ID` e `SQL_STORAGE_FILTERS` | O UUID consultado em `FILE_STORAGE_PATH` coincide com o da URI inserida. O servidor consultou `IE_TYPE` e `DS_EXTENSIONS` em `FILE_STORAGE_FILTER` para `PERSON_FILES`. |
| 08:50:55 | `SQL_GET_DATA` e `SQL_INSERT_ROW_PESSOA_DOCUMENTACAO` | Após consultar `TIPO_DOCUMENTACAO`, o servidor forneceu ao parâmetro `:DS_ARQUIVO` do `INSERT` a URI de `PERSON_FILES` para o PDF. |
| 08:50:55 | `SQL_GET_SINGLE_ROW` | A consulta releu `PESSOA_DOCUMENTACAO` pela mesma sequência do `INSERT`. |

Uma consulta posterior em outra conexão, somente leitura, encontrou um único PDF com esse prefixo no intervalo da inclusão. O UUID pertence ao cadastro de `PERSON_FILES`.

**Limite da evidência.** A aplicação já tinha resolvido a URI de destino ao montar o `INSERT`. A sequência SQL mostra a URI recebida pelo Oracle. A pilha Java nos mesmos arquivos identifica a operação do AppServer que solicitou o armazenamento.

## Métodos de armazenamento no AppServer da OPS_Projetos

Em 28/12/2026, a pilha Java dos arquivos de rastreamento mostrou duas operações distintas. Os números entre parênteses são as linhas da versão observada. As pilhas abaixo estão na ordem de chamada, com os intermediários de infraestrutura omitidos.

### Envio temporário

O primeiro `SQL_STORAGE_PATH_NAMED`, com o parâmetro `TEMP`, partiu do controlador `br.com.wheb.ws.FilesInterface`. Na mesma etapa, o rastro de `OBTER_PARAMETROS_USUARIO` passa por `StorageService$ObjectInput.submit` e `StorageBucketImpl.createObject` ao consultar os parâmetros do driver de arquivos.

```text
FilesInterface.create (176, 189)
  → ObjectStorageService.putObject (274)
  → BaseStorageService.input (59)
  → StorageService.putTemp (151)
  → TasyStorageResources.tempBucket (90)
  → TasyStorageRetriever.getRepository (46, 72)
```

### Gravação no destino do atributo

A classe `com.philips.cci.schematicsframework.tasy.services.ExternalStorageTasyService` resolve o destino e chama `com.philips.app.repository.StorageService.put`. O rastro de `SQL_STORAGE_PATH_NAMED` com `PERSON_FILES` mostra a primeira etapa. Os rastros `SQL_BUCKET_BY_ID` e `SQL_STORAGE_FILTERS` mostram a segunda.

```text
DbPanelActionTasyController.persistRow (93)
  → DbPanelActionService.persistRow (300)
  → DbPanelActionService.insert (517)
  → ExternalStorageTasyService.saveOrUpdateFiles (100, 112)
  → ExternalStorageTasyService.saveFile
      (131) → getTasyStorageUri (218) → TasyStorageRetriever.getRepository (72)
      (132) → saveFileAndAddIntoRow (196) → StorageService.put (113)
             → StorageBucketFactory.newInstance
                 → TasyStorageResources.bucket (161)
                 → TasyStorageResources.loadFilterRule (262)
```

Na mesma inclusão, `DbPanelActionService.insert` entra em `validateRow` na linha 520 e chama `GenericTasyRepository.persistUpdate` na linha 537. O servidor já fornece a URI de `PERSON_FILES` ao SQL. A pilha identifica a entrada no serviço de gravação antes do `INSERT`. Não mostra se o driver move ou copia os bytes, quando remove o temporário ou se desfaz a gravação em caso de erro.

### Teste de chamada independente

Com a conta técnica, `OPTIONS /resources/files` respondeu HTTP 200 com `Allow: HEAD, DELETE, POST, GET, OPTIONS`. A solicitação explícita de WADL também retornou apenas essa lista em texto. O nome Java `put` não define o verbo HTTP da API. O `POST /resources/files` testado anteriormente, sem persistência, produziu uma URI de `TEMP`.

O cliente HTML5 examinado não demonstrou uma rota para invocar `saveFileAndAddIntoRow` ou `StorageService.put` de forma independente. O cadastro de upload em `PLS_FILE_STORAGE_PORTAL` e o catálogo `METODO_JAVA` estavam vazios neste ambiente. As bibliotecas empacotadas no backend e os JARs locais do Maven e do Gradle não contêm as classes identificadas. A ausência de um contrato nessas fontes não exclui outra API do fornecedor.

Não foi possível executar `StorageService.put` diretamente. Esta verificação não enviou outro arquivo nem chamou `persist`, `update` ou rotinas de negócio.

Para um teste direto, obter o contrato de uma operação de Storage independente ou um SDK suportado pelo fornecedor para essa versão. Verificar se a operação aceita a URI temporária ou o arquivo, como recebe o destino e como confirma a URI final. Validar com conteúdo sintético em nova sessão e conferir a ausência de um vínculo de negócio.

## Decisão e homologação

Manter `standalone-confirmed: false` para esse fluxo. A URI inicial não deve ser entregue ao consumidor como `storagePath` definitivo. A API usa visão, painel e atributo para resolver uma combinação autorizada localmente. Somente `feature-code` opcional segue para o multipart.

1. Correlacionar o envio e o salvamento do mesmo anexo em homologação. Comparar a URI retornada por `POST /resources/files`, o valor de `attachedFile`, a resposta do painel e o parâmetro `:DS_ARQUIVO` enviado ao Oracle.
2. Capturar o fluxo com tokens, cookies e conteúdo removidos. Conferir os códigos de função e verificar se existe uma operação de finalização independente de um registro de negócio. Validar separadamente as respostas de senha expirada e usuário bloqueado.
3. Comparar a URI inicial ao caminho vinculado, verificar a retenção após encerrar a sessão e após a limpeza de temporários. Solicitar ao responsável pelo Tasy a confirmação do armazenamento independente para cada contexto e prefixo.
4. Somente após essa confirmação, ajustar `path-prefix` e `standalone-confirmed`. O prefixo termina em barra. Se a operação depender de persistência de negócio, manter desativada. A V1 não inventa uma etapa de finalização.
5. Validar tamanho, caracteres acentuados, renovação e concorrência. Um retorno inesperado após o POST exige conciliação antes de qualquer reenvio. Não há repetição automática do upload.

Se o consumidor desfizer sua transação após o upload, o arquivo poderá ficar órfão. O responsável pela integração deve definir reconciliação e limpeza com a equipe de Storage.
