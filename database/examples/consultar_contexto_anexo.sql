-- Somente leitura. Informe :visao e :atributo, por exemplo 10025465 e DS_ARQUIVO.
-- O resultado lista todas as FKs simples da tabela. A integração escolhe o vínculo
-- de negócio e fornece o valor da chave. Uma visão pode ter mais de uma FK obrigatória.
with campo as (
    select v.nr_sequencia as visao, v.nm_tabela, a.nm_atributo,
           trim(a.ds_valores) as storage_configurado
      from tasy.tabela_visao v
      join tasy.tabela_visao_atributo a on a.nr_sequencia = v.nr_sequencia
     where v.nr_sequencia = :visao
       and a.nm_atributo = upper(trim(:atributo))
       and a.ie_componente = 'sf'
), vinculos as (
    select f.table_name, k.column_name, p.table_name as tabela_pai,
           b.column_name as atributo_pai
      from all_constraints f
      join all_cons_columns k on k.owner = f.owner and k.constraint_name = f.constraint_name
      join all_constraints p on p.owner = f.r_owner and p.constraint_name = f.r_constraint_name
      join all_cons_columns b on b.owner = p.owner and b.constraint_name = p.constraint_name
                             and b.position = k.position
     where f.owner = 'TASY' and f.constraint_type = 'R' and f.status = 'ENABLED'
       and f.table_name in (select nm_tabela from campo)
       and not exists (
           select 1 from all_cons_columns x
            where x.owner = f.owner and x.constraint_name = f.constraint_name and x.position > 1
       )
)
select c.visao, c.nm_tabela, c.nm_atributo, c.storage_configurado,
       s.ie_active as storage_ativo, k.column_name as atributo_fk,
       k.tabela_pai, k.atributo_pai, a.ie_obrigatorio as obrigatorio_na_visao,
       t.data_type as tipo_fk, t.char_length as tamanho_caracteres
  from campo c
  left join tasy.file_storage s on s.nm_storage = c.storage_configurado
  left join vinculos k on k.table_name = c.nm_tabela
  left join tasy.tabela_visao_atributo a on a.nr_sequencia = c.visao and a.nm_atributo = k.column_name
  left join all_tab_columns t on t.owner = 'TASY' and t.table_name = c.nm_tabela
                             and t.column_name = k.column_name
 order by k.column_name;
