# Seshat Release R8 Rules
# Seshat is open-source: shrink unused classes/resources (such as unused Material Extended Icons)
# and enable R8 bytecode optimizations without obfuscating symbol names or stack traces.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
