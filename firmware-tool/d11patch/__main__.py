"""Offline CLI. There is intentionally no flash/connect command."""
import argparse
import json
import sys
from . import __version__,PatchError,load_snapshot,inspect_snapshot,prepare,write_plan,verify_plan


def main(argv=None):
    parser = argparse.ArgumentParser(description='Prepare BSP-D11 native controls from your own verified snapshot. No AI, network, Bluetooth or flashing.')
    parser.add_argument('--version',action='version',version=__version__)
    commands = parser.add_subparsers(dest='command',required=True)
    check = commands.add_parser('inspect',help='Validate a complete inspector snapshot ZIP')
    check.add_argument('snapshot')
    patch = commands.add_parser('prepare',help='Create this owner\'s patched payload and original restore plan')
    patch.add_argument('snapshot')
    patch.add_argument('--output-dir',required=True,help='A new directory; existing files are never overwritten')
    verify = commands.add_parser('verify',help='Recompute a prepared plan from its saved original snapshot')
    verify.add_argument('directory')
    args = parser.parse_args(argv)
    try:
        if args.command == 'inspect':
            result = inspect_snapshot(load_snapshot(args.snapshot))
        elif args.command == 'prepare':
            result = write_plan(prepare(load_snapshot(args.snapshot)),args.output_dir)
        else:
            result = verify_plan(args.directory)
        print(json.dumps({'status':'PASS','command':args.command,'result':result},indent=2))
        return 0
    except (PatchError,OSError) as error:
        print(json.dumps({'status':'REJECTED','reason':str(error),'firmware_written':False},indent=2),file=sys.stderr)
        return 2


if __name__ == '__main__':
    raise SystemExit(main())
