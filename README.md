# Tasy Storage API V1

API Java 21 e Spring Boot 3.5.16 para receber um arquivo em Base64. O projeto inclui um cliente de testes em React e um exemplo de consumidor Oracle. O backend consulta os metadados do Storage diretamente no Oracle da OPS_Projetos.

## Desenvolvimento local

**Início rápido no Windows** — dê dois cliques em [iniciar-api.bat](iniciar-api.bat) ou execute `.\iniciar-api.bat` no PowerShell. O atalho inicia o backend no perfil `dev` e o frontend com Vite, aguarda os dois responderem e abre a tela de testes no navegador padrão. Ele reaproveita os serviços já ativos. Mantenha a janela aberta e use `Ctrl+C` para encerrar os serviços iniciados pelo atalho.

Na primeira execução, confira o JDK 21, o Node.js 22.13 ou superior da série 22 e a [configuração externa](docs/instalacao.md). O atalho executa `npm ci` se a pasta `frontend/node_modules` estiver ausente.

Abra a [interface de testes](http://127.0.0.1:5175/), o [Swagger](http://127.0.0.1:8082/swagger-ui/index.html) ou a [saúde do backend](http://127.0.0.1:8082/actuator/health). No perfil `dev`, a comunicação com o Tasy começa desativada até a configuração do ambiente. A API valida os dados e recusa destinos ainda não homologados.

O usuário técnico de `OPS_Projetos` é `integracoes`. Mantenha a senha somente no arquivo externo `~/.tasy-storage/dev/tasy-credentials.yml`. O [modelo de credenciais](config/tasy-credentials.example.yml) tem a senha em branco.

Em desenvolvimento local, a interface preenche **API Key** com a chave de testes de `~/.tasy-storage/dev/api-key.txt`. Basta clicar em **Testar conexão**. Se você mudar a URL da API, o campo será limpo. O preenchimento manual continua disponível.

Para iniciar manualmente, use os comandos abaixo em terminais separados. O frontend é opcional.

| Terminal | Windows PowerShell | Linux |
| --- | --- | --- |
| Backend | `cd backend; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"` | `cd backend && sh mvnw spring-boot:run -Dspring-boot.run.profiles=dev` |
| Frontend | `cd frontend; npx.cmd vite --host 127.0.0.1 --port 5175 --strictPort` | `cd frontend && npx vite --host 127.0.0.1 --port 5175 --strictPort` |

## Buscar Storage no testador

Na [tela local](http://127.0.0.1:5175/), preencha **Visão** e **Atributo** e clique em **Buscar Storage**. A API identifica o painel, a tabela, o Storage, a chave estrangeira e os campos adicionais com uma consulta ao Oracle a cada busca. A tela exibe o usuário técnico e o resultado da validação da sessão. A consulta dispensa arquivo e não cria registros.

Para habilitar a inclusão de anexos vinculados, consulte o [fluxo de persistência](docs/integracao-tasy.md#anexos-vinculados). Os modelos começam com a escrita desabilitada.

## Teste de envio

Use somente dados sintéticos. O modelo deixa os consumidores desabilitados. Uma chave ativa pode chamar os endpoints disponíveis; visão, atributo, Storage e painel vêm da consulta ao Oracle. O Tasy ainda valida a sessão técnica e as permissões funcionais.

```bash
curl -sS http://127.0.0.1:8082/api/v1/storage/upload \
  -H "X-API-Key: $STORAGE_API_KEY" -H 'Content-Type: application/json' \
  --data "{\"panelCode\":${PANEL_CODE},\"viewCode\":${VIEW_CODE},\"attribute\":\"${ATTRIBUTE}\",\"fileName\":\"teste.txt\",\"contentType\":\"text/plain\",\"base64\":\"SGVsbG8gV29ybGQ=\"}"
```

Na interface, **Testar conexão** verifica a API Key e a disponibilidade HTTP do Tasy com `GET /api/v1/storage/status`. No perfil de desenvolvimento com o Tasy habilitado, **Testar sessão Tasy** chama `POST /api/v1/storage/test-session` para obter ou reutilizar a sessão de `integracoes`. Ambos usam o mesmo cabeçalho e dispensam o envio de arquivos. A sessão autenticada não comprova permissão de gravação.

- [Arquitetura e limites](docs/arquitetura.md)
- [Fluxo da Auditoria e pontos de homologação](docs/integracao-tasy.md)
- [Configuração e execução nativa](docs/instalacao.md)
- [Procedure](database/procedures/enviar_arquivo_storage.sql) e [chamada PL/SQL](database/examples/exemplo_envio_storage.sql)
