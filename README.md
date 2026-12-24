# Tasy Storage API V1

API Java 21 e Spring Boot 3.5.16 para receber um arquivo em Base64. O projeto inclui um cliente de testes em React e um exemplo de consumidor Oracle. O backend não se conecta ao banco.

## Desenvolvimento local

Abra a [interface de testes](http://127.0.0.1:5175/), o [Swagger](http://127.0.0.1:8081/swagger-ui/index.html) ou a [saúde do backend](http://127.0.0.1:8081/actuator/health). No perfil `dev`, a comunicação com o Tasy começa desativada. A API valida os dados e recusa destinos ainda não homologados.

Para iniciar novamente após [preparar os arquivos externos](docs/instalacao.md), use dois terminais na raiz.

| Terminal | Windows PowerShell | Linux |
| --- | --- | --- |
| Backend | `cd backend; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"` | `cd backend && sh mvnw spring-boot:run -Dspring-boot.run.profiles=dev` |
| Frontend | `cd frontend; npm.cmd run dev -- --host 127.0.0.1` | `cd frontend && npm run dev -- --host 127.0.0.1` |

## Teste de envio

Use somente dados sintéticos. O exemplo depende da autorização da integração e do destino. Com a configuração de exemplo habilitada para testes e o destino ainda não homologado, a resposta esperada é `502 STORAGE_DESTINATION_UNCONFIRMED`, sem envio ao Tasy.

```bash
curl -sS http://127.0.0.1:8081/api/v1/storage/upload \
  -H "X-API-Key: $STORAGE_API_KEY" -H 'Content-Type: application/json' \
  --data '{"panelCode":1088627,"viewCode":95507,"attribute":"DS_ARQUIVO","fileName":"teste.txt","contentType":"text/plain","base64":"SGVsbG8gV29ybGQ="}'
```

Para testar só a chave, use `GET /api/v1/storage/status` com o mesmo cabeçalho. A consulta não faz login.

- [Arquitetura e limites](docs/arquitetura.md)
- [Fluxo da Auditoria e pontos de homologação](docs/integracao-tasy.md)
- [Configuração e execução nativa](docs/instalacao.md)
- [Procedure](database/procedures/enviar_arquivo_storage.sql) e [chamada PL/SQL](database/examples/exemplo_envio_storage.sql)
