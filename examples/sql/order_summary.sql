-- dt 当天的订单汇总，${dt} 会被命令行或 yaml 变量替换
SELECT
  order_id,
  user_id,
  amount
FROM kafka_source
WHERE amount > 0
