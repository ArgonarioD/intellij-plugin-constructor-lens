import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile


def main():
    home, sandbox, release, test_plugin = (Path(argument).resolve() for argument in sys.argv[1:5])
    lombok = sys.argv[5]
    gui = sys.argv[6] == 'true'
    release_line = sys.argv[7]
    sandbox.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix='run-', dir=sandbox))
    plugins = run / 'plugins'
    test_plugin_lib = plugins / 'constructor-lens-integration-test' / 'lib'
    test_plugin_lib.mkdir(parents=True)
    (run / 'config' / 'options').mkdir(parents=True)
    with ZipFile(release) as archive:
        archive.extractall(plugins)
    shutil.copy2(test_plugin, test_plugin_lib)

    product = home / 'Resources' / 'product-info.json'
    if not product.is_file():
        product = home / 'product-info.json'
    launch = json.loads(product.read_text(encoding='utf-8'))['launch'][0]
    layout = product.parent
    java = (layout / launch['javaExecutablePath']).resolve()
    classpath = os.pathsep.join(str(home / 'lib' / jar) for jar in launch['bootClassPathJarNames'])
    options = [line for line in (layout / launch['vmOptionsFilePath']).read_text(encoding='utf-8').splitlines() if line.startswith('-')]
    result = run / 'success'
    application = home.parent if home.name == 'Contents' else home
    additional_options = [option.replace('$APP_PACKAGE', str(application)) for option in launch.get('additionalJvmArguments', [])]
    command = [str(java), *options, *additional_options,
               f'-Djava.awt.headless={str(not gui).lower()}', f'-Didea.home.path={home}', f'-Didea.config.path={run / "config"}',
               f'-Didea.system.path={run / "system"}', f'-Didea.plugins.path={run / "plugins"}', f'-Didea.log.path={run / "log"}',
               '-Didea.is.internal=true', '-Djb.consents.confirmation.enabled=false', '-Didea.initially.ask.config=false',
               '-Didea.skip.config.import=true', '-Dsplash=false',
               '-Dide.experimental.ui.onboarding=false',
               '-Didea.auto.reload.plugins=false', '-Didea.disable.non.bundled.plugins=false',
               '-cp', classpath, 'com.intellij.idea.Main', 'constructor-lens-integration-test', str(run), str(result), release_line]
    if lombok:
        command.append(str(Path(lombok).resolve(strict=True)))
    print(f'IDEA integration test sandbox: {run}', flush=True)
    try:
        completed = subprocess.run(command, cwd=home, timeout=120)
    except subprocess.TimeoutExpired:
        sys.exit(f'IDEA integration tests timed out; see {run / "log"}')
    if completed.returncode:
        sys.exit(f'IDEA exited with {completed.returncode}; see {run / "log"}')
    if not result.is_file():
        sys.exit(f'IDEA did not complete the integration tests; see {run / "log"}')
    print(result.read_text(encoding='utf-8'))


if __name__ == '__main__':
    main()
