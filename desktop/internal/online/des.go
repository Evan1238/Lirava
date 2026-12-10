package online

import (
	"crypto/des"
	"encoding/base64"
	"strings"
)

// DesEcbDecryptBase64 decrypts JioSaavn encrypted_media_url tokens using DES-ECB (key "38346591").
func DesEcbDecryptBase64(base64Cipher string, asciiKey string) string {
	if asciiKey == "" {
		asciiKey = "38346591"
	}
	raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(base64Cipher))
	if err != nil || len(raw) == 0 || len(raw)%des.BlockSize != 0 {
		return ""
	}
	key := []byte(asciiKey)
	if len(key) != des.BlockSize {
		return ""
	}
	block, err := des.NewCipher(key)
	if err != nil {
		return ""
	}
	out := make([]byte, len(raw))
	for off := 0; off < len(raw); off += des.BlockSize {
		block.Decrypt(out[off:off+des.BlockSize], raw[off:off+des.BlockSize])
	}
	pad := int(out[len(out)-1])
	if pad >= 1 && pad <= des.BlockSize && pad <= len(out) {
		valid := true
		for i := len(out) - pad; i < len(out); i++ {
			if int(out[i]) != pad {
				valid = false
				break
			}
		}
		if valid {
			out = out[:len(out)-pad]
		}
	}
	return string(out)
}
