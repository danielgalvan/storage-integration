package br.com.tasystorage.exception;

public enum Failure {
    INVALID_REQUEST(400, "Verifique os campos e a estrutura do JSON."),
    INVALID_BASE64(400, "O conteúdo Base64 informado é inválido."),
    EMPTY_FILE(400, "O arquivo está vazio."),
    INVALID_FILE_NAME(400, "Nome de arquivo inválido."),
    INVALID_CONTENT_TYPE(415, "Formato não permitido ou incompatível com o arquivo."),
    FILE_TOO_LARGE(413, "O arquivo ou a requisição excede o limite configurado."),
    INVALID_API_KEY(401, "API Key ausente ou inválida."),
    ACCESS_DENIED(403, "Integração sem permissão para este contexto."),
    STORAGE_ATTRIBUTE_NOT_FOUND(422, "Atributo não encontrado para a visão informada no Tasy."),
    INVALID_STORAGE_CONTEXT(422, "Contexto de armazenamento inválido."),
    INVALID_ATTACHMENT_FIELDS(422, "Verifique o valor da FK e os campos adicionais permitidos para a visão."),
    TASY_NEW_RECORD_FAILED(502, "O Tasy não preparou o registro para o vínculo informado. Confira acesso, visão e FK."),
    TASY_VALIDATION_FAILED(422, "O Tasy rejeitou os dados do registro. Revise os campos obrigatórios."),
    TASY_PERSIST_UNCONFIRMED(502, "Inclusão sem confirmação. Confira o registro no Tasy antes de reenviar."),
    TASY_AUTHENTICATION_FAILED(502, "Falha de autenticação no Tasy."),
    TASY_CREDENTIALS_UNAVAILABLE(503, "Confira o arquivo externo de credenciais do Tasy."),
    TASY_PASSWORD_EXPIRED(502, "A senha do usuário técnico expirou."),
    TASY_USER_LOCKED(502, "O usuário técnico está bloqueado."),
    TASY_STORAGE_ERROR(502, "Falha ao enviar o arquivo ao Tasy. Verifique o resultado antes de reenviar."),
    STORAGE_DESTINATION_UNCONFIRMED(502, "Não foi possível confirmar o destino definitivo no Tasy."),
    SERVICE_UNAVAILABLE(503, "Serviço temporariamente indisponível."),
    TASY_TIMEOUT(504, "Tempo limite do Tasy excedido. Verifique o resultado antes de reenviar."),
    ORACLE_CONFIGURATION(503, "Verifique a configuração Oracle da OPS_Projetos."),
    ORACLE_UNREACHABLE(503, "Oracle da OPS_Projetos inacessível. Confira a VPN e o endereço do banco."),
    ORACLE_QUERY_FAILED(502, "Falha na consulta de metadados do Storage no Oracle da OPS_Projetos."),
    INTERNAL_ERROR(500, "Não foi possível concluir a operação.");

    public final int status;
    public final String message;

    Failure(int status, String message) {
        this.status = status;
        this.message = message;
    }

    public ApiException error() {
        return new ApiException(this);
    }

    public ApiException error(String message) {
        return new ApiException(this, message);
    }
}
