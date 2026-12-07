select c1_0.id,c1_0.author_id,c1_0.body,c1_0.created_at,c1_0.incident_id from comments c1_0 where c1_0.incident_id=$1 order by c1_0.created_at desc,c1_0.id desc fetch first $2 rows only
