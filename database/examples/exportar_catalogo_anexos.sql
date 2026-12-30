-- SQL*Plus / SQLcl. Vincule :view_code e :attribute antes de executar.
-- O resultado é um catálogo de metadados, sem anexos, registros ou credenciais.
whenever sqlerror exit failure rollback
set echo off feedback off heading off pagesize 0 verify off linesize 32767 trimspool on
set long 10000000 longchunksize 32767
set transaction read only;
spool attachment-catalog.json
with campos as (
    select v.nr_sequencia visao, o.nr_sequencia painel, o.nr_seq_ativacao criterio,
           o.cd_funcao funcao, trim(both '/' from f.ds_rota) rota, v.nm_tabela tabela,
           a.nm_atributo atributo, upper(trim(a.ds_valores)) destino, t.char_length tamanho
      from tasy.tabela_visao v
      join tasy.objeto_schematic o on o.nr_seq_visao = v.nr_sequencia and o.nm_tabela = v.nm_tabela
      join tasy.funcao f on f.cd_funcao = o.cd_funcao
      join tasy.tabela_visao_atributo a on a.nr_sequencia = v.nr_sequencia
      join all_tab_columns t on t.owner = 'TASY' and t.table_name = v.nm_tabela
                             and t.column_name = a.nm_atributo
     where v.nr_sequencia = :view_code
       and a.nm_atributo = upper(trim(:attribute))
       and a.ie_componente = 'sf' and a.ie_readonly = 'N' and t.data_type = 'VARCHAR2'
       and o.nr_seq_ativacao is not null
       and exists (select 1 from all_constraints pk join all_cons_columns pc
                     on pc.owner=pk.owner and pc.constraint_name=pk.constraint_name
                    where pk.owner='TASY' and pk.table_name=v.nm_tabela and pk.constraint_type='P'
                      and pk.status='ENABLED' group by pk.constraint_name
                   having count(*)=1 and max(pc.column_name)='NR_SEQUENCIA')
), colunas as (
    select a.nr_sequencia visao, a.nm_atributo nome, t.data_type tipo, t.char_length tamanho,
           a.ie_obrigatorio obrigatorio, case when exists (
              select 1 from all_constraints c join all_cons_columns k
                on k.owner=c.owner and k.constraint_name=c.constraint_name
               where c.owner=t.owner and c.table_name=t.table_name and c.constraint_type='R'
                 and c.status='ENABLED' and k.column_name=t.column_name
                 and not exists (select 1 from all_cons_columns x
                      where x.owner=c.owner and x.constraint_name=c.constraint_name and x.position>1)
           ) then 'S' else 'N' end fk
      from tasy.tabela_visao_atributo a
      join tasy.tabela_visao v on v.nr_sequencia=a.nr_sequencia
      join all_tab_columns t on t.owner='TASY' and t.table_name=v.nm_tabela and t.column_name=a.nm_atributo
     where a.nr_sequencia in (select visao from campos) and a.ie_readonly='N'
       and t.data_type in ('VARCHAR2','CHAR','NUMBER')
       and a.nm_atributo not in ('NR_SEQUENCIA','NM_USUARIO','NM_USUARIO_NREC','DT_ATUALIZACAO','DT_ATUALIZACAO_NREC')
       and nvl(a.ie_componente,'-') <> 'sf'
)
select json_arrayagg(json_object(
           'view-code' value c.visao, 'panel-code' value c.painel, 'attribute' value c.atributo,
           'feature-code' value c.funcao, 'route' value c.rota, 'criteria-code' value c.criterio,
           'table-name' value c.tabela, 'storage-name' value s.nm_storage, 'max-path' value c.tamanho,
           'columns' value (select json_arrayagg(json_object(
                 'name' value a.nome, 'type' value a.tipo, 'length' value a.tamanho,
                 'required' value a.obrigatorio, 'foreign' value a.fk) order by a.nome returning clob)
                 from colunas a where a.visao=c.visao) format json
           returning clob) order by c.visao,c.painel,c.atributo returning clob)
  from campos c
  left join tasy.file_storage s on s.nm_storage=c.destino and s.ie_active='S'
       and exists (select 1 from tasy.file_storage_path p where p.nm_storage=s.nm_storage and p.ie_writable='S');
spool off
rollback;
