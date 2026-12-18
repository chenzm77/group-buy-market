"""Place benchmark tests into a disposable Maven reactor. Never touch the user's source tree."""
from pathlib import Path
import shutil
import os
root = Path.cwd().parent
work = Path(os.environ.get('BENCH_REACTOR', '.work/reactor'))
work.mkdir(parents=True, exist_ok=True)
shutil.copy(root/'pom.xml', work)
for folder in root.glob('group-buy-market-*'):
    if not (folder/'pom.xml').exists(): continue
    for module in [folder, *folder.glob('group-buy-market-*')]:
        if not (module/'pom.xml').exists(): continue
        dest = work/module.relative_to(root)
        dest.mkdir(parents=True,exist_ok=True)
        shutil.copy(module/'pom.xml',dest)
        for sub in ['src','docs/sql']:
            if (module/sub).exists(): shutil.copytree(module/sub,dest/sub,dirs_exist_ok=True)
for name in ['goods','inventory']:
    p='group-buy-market-'+name
    dest=work/p/(p+'-trigger')/'src/test/java'
    for file in Path('java').glob('*.java'):
        if file.name.startswith(('Common',name.title())): shutil.copy(file,dest)
