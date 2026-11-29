package org.example

// A class under a name no rule names, outside the plugin's package: only the namespace check refuses it. expected.txt
// demands exactly that, so scanProbes fails when the check is lost.
class Outside
