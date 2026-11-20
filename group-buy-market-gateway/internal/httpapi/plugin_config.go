package httpapi

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
)

func decodeConfig(rawConfig json.RawMessage, target any) error {
	rawConfig = bytes.TrimSpace(rawConfig)
	if len(rawConfig) == 0 || rawConfig[0] != '{' {
		return fmt.Errorf("组件 config 必须是对象")
	}
	decoder := json.NewDecoder(bytes.NewReader(rawConfig))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(target); err != nil {
		return err
	}
	if err := decoder.Decode(new(any)); err != io.EOF {
		return fmt.Errorf("组件 config 包含多余内容")
	}
	return nil
}
