create or replace procedure enviar_arquivo_storage (
    cd_painel_p     in  number,
    cd_visao_p      in  number,
    ds_atributo_p   in  varchar2,
    nm_arquivo_p    in  varchar2,
    ds_mime_type_p  in  varchar2,
    ds_base64_p     in  clob,
    ds_caminho_p    out varchar2,
    ds_erro_p       out varchar2,
    ie_persistir_p  in  varchar2 default 'N',
    vl_fk_p         in  varchar2 default null,
    ds_campos_p     in  varchar2 default null
) authid current_user is
    ds_url_w          varchar2(4000);
    ds_chave_w        varchar2(4000);
    ds_wallet_w       varchar2(4000);
    ie_contexto_w     boolean := false;
    nr_contexto_w     utl_http.request_context_key;
    req_w             utl_http.req;
    resp_w            utl_http.resp;
    ie_req_w          boolean := false;
    ie_resp_w         boolean := false;
    ie_config_w       boolean := false;
    ie_erro_ant_w     boolean;
    qt_timeout_ant_w  pls_integer;
    qt_timeout_w      constant pls_integer := 200;
    ds_corpo_w        blob;
    ds_resposta_w     clob;
    ds_bloco_w        raw(32767);
    ds_texto_w        varchar2(32767);
    nr_offset_w       pls_integer := 1;
    qt_bytes_w        pls_integer;
    nr_status_w       pls_integer;
    ds_sucesso_w      varchar2(10);
    ds_codigo_w       varchar2(100);
    ds_id_w           varchar2(100);
    ds_mensagem_w     varchar2(2000);

    procedure liberar_recursos is
    begin
        begin
            if ie_resp_w then
                utl_http.end_response(resp_w);
            elsif ie_req_w then
                utl_http.end_request(req_w);
            end if;
        exception when others then null;
        end;
        begin
            if ie_contexto_w then
                utl_http.destroy_request_context(nr_contexto_w);
            end if;
        exception when others then null;
        end;
        if ie_config_w then
            utl_http.set_transfer_timeout(qt_timeout_ant_w);
            utl_http.set_response_error_check(ie_erro_ant_w);
        end if;
        if dbms_lob.istemporary(ds_corpo_w) = 1 then
            dbms_lob.freetemporary(ds_corpo_w);
        end if;
        if dbms_lob.istemporary(ds_resposta_w) = 1 then
            dbms_lob.freetemporary(ds_resposta_w);
        end if;
    end liberar_recursos;
begin
    ds_caminho_p := null;
    ds_erro_p := null;

    -- O pacote confiável do ambiente inicializa o contexto nesta sessão.
    ds_url_w := sys_context('TASY_STORAGE_CTX', 'UPLOAD_URL', 4000);
    ds_chave_w := sys_context('TASY_STORAGE_CTX', 'API_KEY', 4000);
    ds_wallet_w := sys_context('TASY_STORAGE_CTX', 'WALLET_PATH', 4000);
    if ds_url_w is null or not regexp_like(ds_url_w, '^https://[a-zA-Z0-9.-]+(:[0-9]+)?(/[a-zA-Z0-9_-]+)*/api/v1/storage/upload$')
       or ds_chave_w is null or not regexp_like(ds_chave_w, '^[A-Za-z0-9_-]{43}$')
       or ds_wallet_w is null or substr(ds_wallet_w, 1, 5) <> 'file:' then
        ds_erro_p := 'Configuração de URL, API Key ou Wallet indisponível.';
        return;
    end if;

    if ie_persistir_p = 'S' then
        if trim(vl_fk_p) is null or cd_painel_p is not null then
            ds_erro_p := 'Para vincular, informe a FK e deixe o painel nulo.';
            return;
        end if;
        if ds_campos_p is not null and (substr(ltrim(ds_campos_p), 1, 1) <> '{'
           or ds_campos_p is not json strict with unique keys) then
            ds_erro_p := 'Os campos adicionais devem formar um objeto JSON com chaves únicas.';
            return;
        end if;
        ds_url_w := regexp_replace(ds_url_w, '/upload$', '/attachments');
        select json_object(
                   'viewCode' value cd_visao_p,
                   'attribute' value ds_atributo_p,
                   'fk' value vl_fk_p,
                   'additionalFields' value nvl(ds_campos_p, '{}') format json,
                   'fileName' value nm_arquivo_p,
                   'contentType' value ds_mime_type_p,
                   'base64' value ds_base64_p
                   returning blob)
          into ds_corpo_w
          from dual;
    elsif ie_persistir_p = 'N' and vl_fk_p is null and ds_campos_p is null then
        -- O Oracle serializa diretamente em al32utf8. O tamanho do blob é em bytes.
        select json_object(
                   'panelCode' value cd_painel_p,
                   'viewCode' value cd_visao_p,
                   'attribute' value ds_atributo_p,
                   'fileName' value nm_arquivo_p,
                   'contentType' value ds_mime_type_p,
                   'base64' value ds_base64_p
                   returning blob)
          into ds_corpo_w
          from dual;

    else
        ds_erro_p := 'Informe S para vincular ou N para envio independente sem FK e campos adicionais.';
        return;
    end if;

    qt_bytes_w := dbms_lob.getlength(ds_corpo_w);
    dbms_lob.createtemporary(ds_resposta_w, true, dbms_lob.call);
    utl_http.get_transfer_timeout(qt_timeout_ant_w);
    utl_http.get_response_error_check(ie_erro_ant_w);
    ie_config_w := true;
    utl_http.set_transfer_timeout(qt_timeout_w);
    utl_http.set_response_error_check(false);
    nr_contexto_w := utl_http.create_request_context(
        wallet_path => ds_wallet_w, wallet_password => null, enable_cookies => false);
    ie_contexto_w := true;
    req_w := utl_http.begin_request(ds_url_w, 'POST', 'HTTP/1.1', nr_contexto_w);
    ie_req_w := true;
    utl_http.set_follow_redirect(req_w, 0);
    utl_http.set_persistent_conn_support(req_w, false);
    utl_http.set_header(req_w, 'Content-Type', 'application/json; charset=UTF-8');
    utl_http.set_header(req_w, 'Accept', 'application/json');
    utl_http.set_header(req_w, 'X-API-Key', ds_chave_w);
    utl_http.set_header(req_w, 'Content-Length', to_char(qt_bytes_w, 'fm9999999990'));
    while nr_offset_w <= qt_bytes_w loop
        ds_bloco_w := dbms_lob.substr(ds_corpo_w, 32767, nr_offset_w);
        utl_http.write_raw(req_w, ds_bloco_w);
        nr_offset_w := nr_offset_w + utl_raw.length(ds_bloco_w);
    end loop;

    resp_w := utl_http.get_response(req_w);
    ie_req_w := false;
    ie_resp_w := true;
    nr_status_w := resp_w.status_code;
    utl_http.set_body_charset(resp_w, 'UTF-8');
    begin
        loop
            utl_http.read_text(resp_w, ds_texto_w, 8000);
            if ds_texto_w is not null then
                dbms_lob.writeappend(ds_resposta_w, length2(ds_texto_w), ds_texto_w);
            end if;
        end loop;
    exception
        when utl_http.end_of_body then null;
    end;
    utl_http.end_response(resp_w);
    ie_resp_w := false;

    select json_value(ds_resposta_w, '$.success' returning varchar2(10) null on error),
           json_value(ds_resposta_w, '$.storagePath' returning varchar2(4000) null on error),
           json_value(ds_resposta_w, '$.errorCode' returning varchar2(100) null on error),
           json_value(ds_resposta_w, '$.requestId' returning varchar2(100) null on error),
           json_value(ds_resposta_w, '$.message' returning varchar2(2000) null on error)
      into ds_sucesso_w, ds_caminho_p, ds_codigo_w, ds_id_w, ds_mensagem_w
      from dual;

    if nr_status_w <> 200 or nvl(ds_sucesso_w, 'false') <> 'true'
       or ds_caminho_p is null or ds_caminho_p not like 'tasy-storage://_%' then
        ds_caminho_p := null;
        ds_erro_p := 'HTTP ' || nr_status_w || ' ' || nvl(ds_codigo_w, 'INVALID_RESPONSE')
                   || ' ' || nvl(ds_mensagem_w, 'Resposta sem confirmação de armazenamento.')
                   || case when ds_id_w is not null then ' [requestId=' || ds_id_w || ']' end;
    end if;
    liberar_recursos;
exception
    when others then
        ds_caminho_p := null;
        ds_erro_p := 'Falha de comunicação ou processamento (' || sqlcode
                   || '). Verifique o resultado antes de reenviar.';
        liberar_recursos;
end enviar_arquivo_storage;
/
