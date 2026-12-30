set serveroutput on
declare
    ds_base64_w     clob;
    ds_caminho_w    varchar2(4000);
    ds_erro_w       varchar2(4000);
begin
    ds_base64_w := 'SGVsbG8gV29ybGQ=';

    enviar_arquivo_storage(
        cd_painel_p    => :panel_code,
        cd_visao_p     => :view_code,
        ds_atributo_p  => :attribute,
        nm_arquivo_p   => 'teste.txt',
        ds_mime_type_p => 'text/plain',
        ds_base64_p    => ds_base64_w,
        ds_caminho_p   => ds_caminho_w,
        ds_erro_p      => ds_erro_w
    );

    dbms_output.put_line(ds_caminho_w);
    dbms_output.put_line(ds_erro_w);
end;
/
