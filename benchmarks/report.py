"""Render a self-contained report from the full run. Python 3 standard library only."""
from pathlib import Path
from statistics import median
import csv
import re
import sys
from html import escape

root = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).parent/'results')
def read(name):
    with (root/(name+'.csv')).open() as f:
        return list(csv.DictReader(f))

def group(data, mode, n=None, rounds=3):
    rows = [r for r in data if r['mode']==mode and (n is None or int(r['workers'])==n)]
    if len(rows)!=rounds or {int(r['round']) for r in rows}!=set(range(1,rounds+1)):
        raise ValueError((mode, n, 'missing / duplicate rounds'))
    return rows

def values(rows,k):
    return [float(r[k]) for r in rows]

def med(rows,k='ok_per_s'):
    return median(values(rows,k))

def total(rows,k):
    return sum(int(r[k]) for r in rows)

def rate(rows):
    return f"{med(rows):,.0f}"

def spread(rows):
    v=values(rows,'ok_per_s')
    return f'{min(v):,.0f} – {max(v):,.0f}'

def table(headers, rows):
    head=''.join(f'<th>{s}</th>' for s in headers.split('|'))
    body=''.join('<tr>'+''.join(f'<td>{escape(str(x))}</td>' for x in row)+'</tr>' for row in rows)
    return f'<div class="scroll"><table><thead><tr>{head}</tr></thead><tbody>{body}</tbody></table></div>'

def bars(series, title):
    scale=max(v for _,v in series)
    plots=''.join(f'<div class="bar"><span>{k}</span><i><b style="width:{100*v/scale:.2f}%"></b></i><strong>{v:,.0f}</strong></div>' for k,v in series)
    return f'<div class="plot"><h3>{title}</h3>{plots}</div>'

def tr(label, rows):
    return [label,rate(rows),spread(rows)]+[f'{med(rows,k):.2f}' for k in ('p50_ms','p95_ms','p99_ms')]

def validate(rows):
    for row in rows:
        n=int(row['requests'])
        ok=n-int(row['errors']) if 'errors' in row else int(row['ok'])
        if ('rejected' in row and ok+int(row['rejected'])!=n
            or abs(ok/float(row['seconds'])-float(row['ok_per_s']))>max(.02, float(row['ok_per_s'])*.001)):
            raise ValueError(('inconsistent totals',row))
        lat=[float(row[k]) for k in ['p50_ms','p95_ms','p99_ms','max_ms']]
        if sorted(lat)!=lat or lat[0]<0:
            raise ValueError(('invalid latency',row))

goods,inv,gw,extra = map(read,['goods','inventory','gateway','extra/gateway'])
validate(goods+inv+gw+extra)
if len(goods)!=95 or len(inv)!=10 or len(read('stock'))!=9:
    raise ValueError('Expected a complete run, not a smoke test')
for row in read('stock'):
    expected=1 if row['mode']=='duplicate' else min(int(row['requests']),int(row['initial']))
    if (not all(int(row[k])==expected for k in ['reservations','detail_units','locked'])
        or expected+int(row['available'])!=int(row['initial'])):
        raise ValueError(('inventory checks failed',row))
race,=read('races')
if (race['pairs']!=race['cancelled'] or race['pairs']!=race['rejected_late_try']
    or int(race['try_first'])+int(race['cancel_first'])!=int(race['pairs'])
    or int(race['locked_quota']) or int(race['locked_stock'])):
    raise ValueError(('reservation race checks failed',race))
if total(gw+extra,'errors') or len(gw)!=36 or len(extra)!=14:
    raise ValueError('Incomplete gateway data or failed requests')
hot=[('直读 MySQL','mysql'),('普通缓存','plain'),('令牌缓存','token')]
paths=[('直连 HTTP 上游','direct'),('HTTP 代理','proxy'),('代理 + 鉴权','auth'),('代理 + 鉴权 + 限流','limit'),('Dubbo 回显','echo'),('Dubbo 读快照','snapshot')]
base,pooled=[group(extra,m,32,4) for m in ('proxy','pooled')]
steady=group(extra,'snapshot',48,6)
tps=total(steady,'requests')/sum(values(steady,'seconds'))
sql,plain,token=[group(goods,m,100) for _,m in hot]
cold=[]
for m,ms in [('plain',0),('token',0),('plain',50),('token',50),('token',500)]:
    rows=group(goods,f'burst_{m}_{ms}',500,10)
    counts=values(rows,'loads')
    cold.append(['普通' if m=='plain' else '令牌',ms,f'{min(counts):.0f} – {max(counts):.0f}',total(rows,'ok'),total(rows,'rejected'),f'{med(rows,"p99_ms"):.2f}'])
content=[]
add=content.append
add(f"""<header><small>GROUP BUY MARKET　 /　 LOCAL BENCHMARK</small>
<h1>拼团商城 · 本机压测报告</h1>
<p>商品快照、库存预占与 Go 网关 · 单机闭环负载 · MySQL 与 Redis 运行于 Docker</p>
<div class="tiles"><div>同一冷键每轮回源次数<strong>{cold[0][2].split()[0]} → {cold[1][2].split()[0]}</strong>500 个任务同时放行</div>
<div>库存预占成功 / 初始库存<strong>{group(inv,'rush',64,1)[0]['ok']} / 1,000</strong>10,000 个不同订单</div>
<div>跨语言读快照 · 成功请求每秒<strong>{tps:,.0f}</strong>48 并发 · 6 × 10 秒</div></div></header>
<p>吞吐、延迟分别取各轮中位数，延迟单位为毫秒。范围为最慢到最快一轮的成功吞吐。常规对照跑 3 轮。各项测量边界不同，不能相加或换算为整个商城的容量。</p>""")
add('<section><small>01　GOODS</small><h2>缓存的收益在哪里？</h2><p>直接调用商品快照读取方法，校验一个 SPU、两个 SKU 和规格数据。数据库组每次通过 MyBatis 读取。普通缓存组在 Redis 未命中时直接查库回填。项目组由一个请求持有短期令牌，其他请求限时等待，回填时再次校验令牌归属。</p>')
add(bars([(label,med(group(goods,m,100))) for label,m in hot],'100 并发 · 每秒成功读取的商品快照'))
add(f"""<p>令牌缓存的热读吞吐为直读数据库的 <b>{med(token)/med(sql):.1f} 倍</b>。普通缓存与令牌缓存都已预热。令牌的主要价值体现在同一商品同时失效时。下表保留各轮吞吐波动。</p>""")
add(table('并发 · 读取方式|成功 / 秒|各轮范围|P50|P95|P99|拒绝合计',
          [tr(f'{n} · {label}',r)+[total(r,'rejected')] for n in [10,50,100,200,500] for label,m in hot for r in [group(goods,m,n)]]))
add('<h3>单键失效 · 每组 10 轮，每轮 500 个任务</h3><p>额外延时加在仓储读完数据之后、事务返回之前。回源按仓储加载次数统计。延迟包含被拒绝的请求。</p>')
add(table('缓存|额外延时|每轮回源范围|成功合计|繁忙合计|P99',cold))
add('<p class="note">保护数据库的代价是等待上限。额外延时 500 ms 超出 400 ms 等待预算时，未获令牌的请求可能收到 PRODUCT_DETAIL_BUSY。不能只看回源次数。</p>')
add('<h3>失效后的旧值回填</h3><p>暂停已读旧价的请求，提交新价后直接删缓存，再让新请求回填，最后放行旧请求。检查下一次读取是否倒退。这里没有经过消息队列，也没有要求已经读到旧价的请求返回新价。</p>')
add(table('策略|构造次数|后续读取旧值次数',[[r['mode'],r['repetitions'],r['stale']] for r in read('stale')]))
add('</section><section><small>02　INVENTORY</small><h2>同一行库存的竞争成本</h2>')
stocks=[(k,group(inv,m,32)) for k,m in [('单个 SKU','hot'),('100 个 SKU','spread')]]
add(bars([(k,med(r)) for k,r in stocks],'32 并发 · 每轮 3,000 次成功预占 · 每秒事务数'))
add(table('分布|成功 / 秒|各轮范围|P50|P95|P99|行锁等待次数|累计等待 ms',
          [tr(k,r)+[int(med(r,'lock_waits')),int(med(r,'wait_ms'))] for k,r in stocks]))
add('<p>行锁等待为专用 MySQL 实例的全局计数增量，多个事务同时等待时会累加。测试到库存应用服务的本地事务为止，不含订单协调、跨服务网络和消息投递。</p><h3>业务结果与数据库核对</h3>')
add(table('场景|请求|成功返回|预占记录|明细件数|冻结|可用',
          [[{'rush':'不同订单抢购','duplicate':'同一订单重试'}[r['mode']]]+[r[k] for k in ['requests','accepted','reservations','detail_units','locked','available']] for r in read('stock') if r['mode'] in ['rush','duplicate']]))
add(table('竞争组数|Try 先占|Cancel 先占|最终取消|迟到 Try 被拒|库存仍冻结|额度仍冻结',[list(r.values()) for r in read('races')]))
add('<p>抢购的库存不足属于预期业务拒绝。同一订单重试成功表示返回已有结果。每组 Try 与 Cancel 同步起跑，结束后再发一次迟到 Try，逐单验证取消终态。</p></section>')
add('<section><small>03　GATEWAY</small><h2>从 HTTP 到 Java 商品快照</h2><p>代理、鉴权和限流逐项叠加。两条 Dubbo 路径为公开访问，使用固定地址和真实 Hessian2 通信。回显只校验入参，读快照另查 Redis 并校验 SKU，两者都返回短字符串。直连 HTTP 绕过网关。</p><p class="note">跨语言实测路径<br><b>HTTP 发压端 → Go 网关 → Dubbo 泛化调用 → Java 测试接口 → 商品快照缓存 → Redis</b><br>校验商品 ID 和 SKU 数量后返回短字符串，未调用库存、营销和拼团服务，未传输完整商品详情。</p>')
add(table('并发 · 路径|成功 / 秒|各轮范围|P50|P95|P99|网关 B/请求|错误',
          [tr(f'{n} · {label}',r)+['—' if m=='direct' else f'{med(r,"bytes_per_request"):,.0f}',total(r,'errors')] for n in [8,48] for label,m in paths for r in [group(gw,m,n)]]))
add(f"""<h3>延长观察 · 48 并发读取快照</h3><p>6 个连续测量窗口共校验 <b>{total(steady,'requests'):,}</b> 次响应，错误 {total(steady,'errors')} 次。按总请求量与窗口时长合算 <b>{tps:,.0f} 次/秒</b>。窗口间有统计间隔。单窗口 P99 的中位数为 {med(steady,'p99_ms'):.2f} ms。</p>""")
add(table('窗口|请求数|成功 / 秒|P95|P99|最大延迟',[[r[k] for k in ['round','requests','ok_per_s','p95_ms','p99_ms','max_ms']] for r in steady]))
add('<h3>测试副本实验 · HTTP 转发缓冲区复用</h3><p>在同一进程交替测试两条路由，每条 4 轮，每轮 5 秒，32 并发。实验路径给 ReverseProxy 配置复用 32 KiB 缓冲区的 BufferPool。业务源码未改动。</p>')
add(table('路径|成功 / 秒|各轮范围|P50|P95|P99|B/请求', [tr(k,r)+[f'{med(r,"bytes_per_request"):,.0f}'] for k,r in [('原路径',base),('复用缓冲区',pooled)]]))
add(f"""<p class="note">每请求分配量变化 <b>{med(pooled,'bytes_per_request')/med(base,'bytes_per_request')-1:+.1%}</b>，成功吞吐变化 <b>{med(pooled)/med(base)-1:+.1%}</b>。分配量来自网关进程 TotalAlloc 增量，不代表常驻内存。此结论仅针对小响应 HTTP 代理。</p>""")
if (root/'repeat/gateway.csv').exists():
    repeat=read('repeat/gateway')
    validate(repeat)
    if len(repeat)!=14 or total(repeat,'errors'):
        raise ValueError('Check independent repeat')
    summary=[]
    for k,data in [('首次',extra),('复测',repeat)]:
        a,b=[group(data,m,32,4) for m in ('proxy','pooled')]
        s=group(data,'snapshot',48,6)
        summary.append([k,rate(a),rate(b),f'{med(b)/med(a)-1:+.1%}',
            f'{med(b,"bytes_per_request")/med(a,"bytes_per_request")-1:+.1%}',
            f'{total(s,"requests")/sum(values(s,"seconds")):,.0f}',f'{med(s,"p99_ms"):.2f}',total(s,'errors')])
    add('<h3>更换临时数据卷与进程后再次验证</h3><p>前四个指标为 32 并发的 HTTP 代理对照。最后三项为 48 并发的跨语言读快照，P99 取 6 个窗口的中位数。两次均使用同一台机器。</p>')
    add(table('运行|代理 / 秒|复用 / 秒|吞吐变化|分配变化|快照 / 秒|快照 P99|快照错误',summary))
micros=[]
for flag,label in [('false','Select'),('true','SelectForDispatch')]:
    runs=re.findall('dispatch='+flag+r'-\d+\s+\d+\s+([\d.]+) ns/op\s+(\d+) B/op\s+(\d+) allocs/op',(root/'route.txt').read_text())
    if len(runs)!=5: raise ValueError('check route.txt')
    micros.append([label]+[median(map(float,col)) for col in zip(*runs)])
add('<h3>路由匹配与选版微基准 · 5 轮中位数</h3>')
add(table('方法|ns/op|B/op|分配次数/op',micros))
add('</section><section><small>04　SCOPE</small><h2>如何解读这些数字</h2><p>压测端与应用共享主机资源。每个并发任务收到响应后再发下一次请求，服务变慢时到达率会随之下降。结果用于对比实现，未测固定到达率下的饱和点、持续稳定性或生产容量。100 个热点商品来自 10 万个 SPU。没有部署完整商城、Nacos、RocketMQ 或外部支付渠道。</p><pre>'+escape((root/'environment.txt').read_text())+'</pre></section>')
style="""
*{box-sizing:border-box}body{background:#f3f6fa;margin:0;font:15px/1.7 -apple-system,BlinkMacSystemFont,"PingFang SC",sans-serif;color:#132e46}main{max-width:1060px;margin:32px auto;padding:0 18px}header,section{background:white;border:1px solid #dbe4ec;border-radius:16px;padding:28px 32px;margin:20px 0}header{background:#102e43;color:#fff}h1,h2,h3,p{margin:6px 0 14px}h1,h2{line-height:1.35}h3{margin-top:22px;font-size:16px}small{font-weight:700;letter-spacing:2px;color:#007769}header small,header strong{color:#82efce}.tiles{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}.tiles div{background:#1b4057;padding:12px;border-radius:8px;font-size:13px}.tiles strong{display:block;font-size:26px}p{color:#425970}header p{color:#e3eef4}.scroll,pre{overflow:auto}table{width:100%;border-collapse:collapse;margin:10px 0 18px;font-size:14px}td,th{padding:7px 10px;white-space:nowrap;text-align:right;font-variant-numeric:tabular-nums;border-bottom:1px solid #e4edf3}th{color:#34526e;background:#eff5fa}td:first-child,th:first-child{text-align:left}tr:hover{background:#edfbf7}.bar{display:grid;grid-template-columns:100px 1fr 65px;gap:10px;align-items:center;padding:3px 0}.bar strong{text-align:right}i{background:#eef2f5}i,b{border-radius:4px}i b{background:#008272;display:block;height:14px}.bar:nth-child(2) b{background:#527caa}.plot{margin-bottom:20px}.note{background:#edf8f6;padding:14px;border-left:3px solid #008272}pre{font-size:12px;white-space:pre-wrap;overflow-wrap:anywhere}
@media(max-width:660px){header,section{padding:15px}.tiles{grid-template-columns:1fr}h1{font-size:24px}}
@media print{main{margin:0;padding:0}body{background:white}section,header{border:0;padding:0}header,header strong,header small,header p{color:#132e46}table,.plot,.tiles{break-inside:avoid}h2,h3{break-after:avoid}.scroll{overflow:visible}td,th{padding:4px;font-size:11px}}
"""
(root/'report.html').write_text('<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>拼团商城 · 本机压测报告</title><style>'+style+'</style><main>'+''.join(content)+'</main></html>')

