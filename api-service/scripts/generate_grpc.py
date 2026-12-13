"""Генерация клиента из recommendation-service/src/main/proto/recommendations.proto."""
import argparse
import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.request import urlopen

import grpc_tools
from grpc_tools import protoc

API_ROOT = Path(__file__).resolve().parents[1]
JAVA_PROTO = API_ROOT.parent / "recommendation-service" / "src" / "main" / "proto"
# Buf Technologies, Inc., Apache-2.0. Схема опций из Protovalidate v1.0.0.
VALIDATE_URL = (
    "https://raw.githubusercontent.com/bufbuild/protovalidate/v1.0.0/"
    "proto/protovalidate/buf/validate/validate.proto"
)
VALIDATE_SHA256 = "780f450e5e1b773cb6c52d32b93655ec915187d2c777aa9ddc0119b573c1e1d2"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--validate-proto", type=Path, help="Локальная копия закреплённого validate.proto")
    args = parser.parse_args()
    if args.validate_proto:
        schema = args.validate_proto.read_bytes()
    else:
        with urlopen(VALIDATE_URL, timeout=30) as response:
            schema = response.read()
    if hashlib.sha256(schema).hexdigest() != VALIDATE_SHA256:
        raise SystemExit("Неверная контрольная сумма validate.proto")

    with TemporaryDirectory() as temp_dir:
        validate = Path(temp_dir) / "buf" / "validate" / "validate.proto"
        validate.parent.mkdir(parents=True)
        validate.write_bytes(schema)
        includes = [
            "protoc",
            f"-I{Path(grpc_tools.__file__).parent / '_proto'}",
            f"-I{temp_dir}",
            f"-Iapp/grpc_client={JAVA_PROTO}",
            f"--python_out={API_ROOT}",
        ]
        if protoc.main([*includes, str(validate)]):
            raise SystemExit("Не удалось сгенерировать модуль Buf Validate")
        if protoc.main([
            *includes, f"--grpc_python_out={API_ROOT}", str(JAVA_PROTO / "recommendations.proto"),
        ]):
            raise SystemExit("Не удалось сгенерировать клиент рекомендаций")
        generated_validate = API_ROOT / "buf" / "validate" / "validate_pb2.py"
        generated_validate.write_bytes(
            b"# Derived from Protovalidate v1.0.0 by Buf Technologies, Inc. (Apache-2.0).\n"
            + generated_validate.read_bytes()
        )


if __name__ == "__main__":
    main()
