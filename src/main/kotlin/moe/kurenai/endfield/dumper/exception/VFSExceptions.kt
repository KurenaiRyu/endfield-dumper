package moe.kurenai.endfield.dumper.exception


class VFSException(message: String, cause: Throwable? = null) : Exception(message, cause)

class EndfieldDumperBlockNotFoundException(val hashDirectory: String) :
    EndfieldDumperException("block directory not found: $hashDirectory")

class EndfieldDumperChunkNotFoundException(val chunkFileName: String) :
    EndfieldDumperException("chunk file not found: $chunkFileName")
