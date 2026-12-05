package org.dromara.easyai.yolo;


import org.dromara.easyai.config.ResnetConfig;
import org.dromara.easyai.entity.Box;
import org.dromara.easyai.entity.ThreeChannelMatrix;
import org.dromara.easyai.function.ReLu;
import org.dromara.easyai.i.OutBack;
import org.dromara.easyai.i.Preprocess;
import org.dromara.easyai.nerveCenter.NerveManager;
import org.dromara.easyai.nerveEntity.SensoryNerve;
import org.dromara.easyai.resnet.ResnetInput;
import org.dromara.easyai.resnet.ResnetManager;
import org.dromara.easyai.resnet.entity.BatchBody;
import org.dromara.easyai.tools.NMS;
import org.dromara.easyai.tools.Picture;
import org.dromara.easyai.tools.SoftNMS;

import java.util.*;

public class FastYolo {
    private final YoloConfig yoloConfig;
    private final NerveManager typeNerveManager;//识别网络
    private final ResnetManager resnetManager;//resnet分类网络
    private final List<TypeBody> typeBodies = new ArrayList<>();//样本数据及集合
    private final int winWidth;
    private final int winHeight;
    private final int widthStep;
    private final int heightStep;
    private final float trustTh;
    private final boolean resnet;
    private final ResYoloConfig resYoloConfig;
    private final int enh;//循环次数
    private final float stepReduce;//训练步长
    private final float iouTh;//交并比阈值
    private final float containIouTh;//判断是否为检测物阈值
    private final float pth;//概率阈值
    private final float otherPTh;
    private final Map<Integer, Float> pd = new HashMap<>();
    private int ready = 0;
    private final boolean powerTrust;
    private final boolean softNMS;//是否使用软nms
    private final float softNMSTh;//如果使用软nms则消除nms阈值

    public FastYolo(YoloConfig yoloConfig) throws Exception {
        float stepReduce = yoloConfig.getCheckStepReduce();
        this.yoloConfig = yoloConfig;
        this.enh = yoloConfig.getEnhance();
        this.iouTh = yoloConfig.getIouTh();
        this.containIouTh = yoloConfig.getContainIouTh();
        this.pth = yoloConfig.getPth();
        this.otherPTh = yoloConfig.getOtherPth();
        softNMS = yoloConfig.isSoftNMS();
        softNMSTh = yoloConfig.getSoftNMSTh();
        powerTrust = yoloConfig.isPowerTrust();
        resnet = false;
        this.stepReduce = yoloConfig.getStepReduce();
        winHeight = yoloConfig.getWindowHeight();
        winWidth = yoloConfig.getWindowWidth();
        widthStep = (int) (winWidth * stepReduce);
        heightStep = (int) (winHeight * stepReduce);
        resYoloConfig = null;
        resnetManager = null;
        trustTh = yoloConfig.getTrustTh();
        float pdRate = yoloConfig.getBackGroundPD();
        if (pdRate <= 0.9f && pdRate > 0) {
            pd.put(yoloConfig.getTypeNub() + 1, pdRate);
        }
        if (stepReduce <= 1 && widthStep > 0 && heightStep > 0) {
            typeNerveManager = new NerveManager(3, yoloConfig.getHiddenNerveNub(), yoloConfig.getTypeNub() + 1,
                    yoloConfig.getHiddenDeep(), new ReLu(), yoloConfig.getStudyRate(), yoloConfig.getRegularModel(), yoloConfig.getRegular()
                    , yoloConfig.getCoreNumber(), yoloConfig.getLayGMaxTh(), yoloConfig.getGMaxTh(), false);
            typeNerveManager.initImageNet(yoloConfig.getChannelNo(), yoloConfig.getKernelSize(), winHeight, winWidth, true,
                    yoloConfig.isShowLog(), yoloConfig.getStudyRate(), new ReLu(), yoloConfig.getMinFeatureValue(), yoloConfig.getStudyRate()
                    , yoloConfig.isCutLayG(), yoloConfig.getDcnDeep());
        } else {
            throw new Exception("The stepReduce must be (0,1] and widthStep ,heightStep must Greater than 0");
        }
    }

    public FastYolo(ResYoloConfig resYoloConfig) throws Exception {
        float stepReduce = resYoloConfig.getCheckStepReduce();
        this.stepReduce = resYoloConfig.getStepReduce();
        this.iouTh = resYoloConfig.getIouTh();
        this.containIouTh = resYoloConfig.getContainIouTh();
        this.pth = resYoloConfig.getPth();
        this.otherPTh = resYoloConfig.getOtherPth();
        softNMS = resYoloConfig.isSoftNMS();
        softNMSTh = resYoloConfig.getSoftNMSTh();
        powerTrust = resYoloConfig.isPowerTrust();
        winHeight = resYoloConfig.getWindowSize();
        winWidth = resYoloConfig.getWindowSize();
        trustTh = resYoloConfig.getTrustTh();
        this.enh = resYoloConfig.getEnhance();
        widthStep = (int) (winWidth * stepReduce);
        heightStep = (int) (winHeight * stepReduce);
        resnet = true;
        typeNerveManager = null;
        yoloConfig = null;
        this.resYoloConfig = resYoloConfig;
        float pdRate = resYoloConfig.getBackGroundPD();
        if (pdRate <= 0.9f && pdRate > 0) {
            pd.put(resYoloConfig.getTypeNub() + 1, pdRate);
        }
        if (pdRate <= 0) {
            throw new IllegalAccessException("pdRate 必须大于0");
        }
        if (stepReduce <= 1 && widthStep > 0 && heightStep > 0) {
            ResnetConfig resnetConfig = getResYoloConfig(resYoloConfig);
            resnetManager = new ResnetManager(resnetConfig, new ReLu());
        } else {
            throw new IllegalAccessException("The stepReduce must be (0,1] and widthStep ,heightStep must Greater than 0");
        }
    }

    public NerveManager getTypeNerveManager() {
        return typeNerveManager;
    }

    public ResnetManager getResnetManager() {
        return resnetManager;
    }

    private ResnetConfig getResYoloConfig(ResYoloConfig resYoloConfig) {
        ResnetConfig resnetConfig = new ResnetConfig();
        resnetConfig.setSize(resYoloConfig.getWindowSize());
        resnetConfig.setStudyRate(resYoloConfig.getStudyRate());
        resnetConfig.setRegularModel(resYoloConfig.getRegularModel());
        resnetConfig.setRegular(resYoloConfig.getRegular());
        resnetConfig.setHiddenNerveNumber(resYoloConfig.getHiddenNerveNub());
        resnetConfig.setTypeNumber(resYoloConfig.getTypeNub() + 1);
        resnetConfig.setSoftMax(true);
        resnetConfig.setShowLog(resYoloConfig.isShowLog());
        resnetConfig.setChannelNo(resYoloConfig.getChannelNo());
        resnetConfig.setHiddenDeep(resYoloConfig.getHiddenDeep());
        resnetConfig.setMinFeatureSize(resYoloConfig.getMinFeatureValue());
        resnetConfig.setGMaxTh(resYoloConfig.getGMaxTh());
        resnetConfig.setBatchSize(resYoloConfig.getBatchSize());
        resnetConfig.setLayGMaxTh(resYoloConfig.getLayGMaxTh());
        resnetConfig.setDcnDeep(resYoloConfig.getTypeDcnDeep());
        resnetConfig.setPositionModel(true);
        return resnetConfig;
    }

    private void insertYoloBody(YoloBody yoloBody) throws Exception {
        boolean here = false;
        for (TypeBody typeBody : typeBodies) {
            if (typeBody.getTypeID() == yoloBody.getTypeID()) {
                here = true;
                typeBody.insertYoloBody(yoloBody);
                break;
            }
        }
        if (!here) {//不存在
            TypeBody typeBody;
            if (resnet) {
                typeBody = new TypeBody(winWidth);
            } else {
                typeBody = new TypeBody(yoloConfig, winWidth, winHeight);
            }
            typeBody.setTypeID(yoloBody.getTypeID());
            typeBody.setMappingID(typeBodies.size() + 1);
            typeBody.insertYoloBody(yoloBody);
            typeBodies.add(typeBody);
        }
    }

    public void insertModel(YoloModel yoloModel) throws Exception {
        ready = yoloModel.getReady();
        if (resnet) {
            resnetManager.insertModel(yoloModel.getResnetModel());
        } else {
            typeNerveManager.insertConvModel(yoloModel.getTypeModel());
        }
        List<TypeModel> typeModels = yoloModel.getTypeModels();
        for (TypeModel typeModel : typeModels) {
            TypeBody typeBody = getTypeBody(typeModel);
            if (!resnet) {
                typeBody.getPositionNerveManager().insertConvModel(typeModel.getPositionModel());
            }
            typeBodies.add(typeBody);
        }
    }

    private TypeBody getTypeBody(TypeModel typeModel) throws Exception {
        TypeBody typeBody;
        if (resnet) {
            typeBody = new TypeBody(winWidth);
        } else {
            typeBody = new TypeBody(yoloConfig, winWidth, winHeight);
        }
        typeBody.setTypeID(typeModel.getTypeID());
        typeBody.setMappingID(typeModel.getMappingID());
        typeBody.setMinWidth(typeModel.getMinWidth());
        typeBody.setMinHeight(typeModel.getMinHeight());
        typeBody.setMaxWidth(typeModel.getMaxWidth());
        typeBody.setMaxHeight(typeModel.getMaxHeight());
        return typeBody;
    }

    public YoloModel getModel() throws Exception {
        YoloModel yoloModel = new YoloModel();
        yoloModel.setReady(ready);
        if (resnet) {
            yoloModel.setResnetModel(resnetManager.getModel());
        } else {
            yoloModel.setTypeModel(typeNerveManager.getConvModel());
        }
        List<TypeModel> typeModels = new ArrayList<>();
        for (TypeBody typeBody : typeBodies) {
            TypeModel typeModel = new TypeModel();
            typeModel.setTypeID(typeBody.getTypeID());
            typeModel.setMappingID(typeBody.getMappingID());
            typeModel.setMinHeight(typeBody.getMinHeight());
            typeModel.setMinWidth(typeBody.getMinWidth());
            typeModel.setMaxWidth(typeBody.getMaxWidth());
            typeModel.setMaxHeight(typeBody.getMaxHeight());
            if (!resnet) {
                typeModel.setPositionModel(typeBody.getPositionNerveManager().getConvModel());
            }
            typeModels.add(typeModel);
        }
        yoloModel.setTypeModels(typeModels);
        return yoloModel;
    }

    private Box getBox(int i, int j, int maxX, int maxY, PositionBack positionBack, TypeBody typeBody,
                       YoloTypeBack yoloTypeBack, float myTrust) {
        float zhou = winHeight + winWidth;
        Box box = null;
        float centerX, centerY, trust;
        int width, height;
        if (positionBack != null) {
            centerX = i - positionBack.getDistX() * zhou;
            centerY = j - positionBack.getDistY() * zhou;
            width = (int) typeBody.getRealWidth(positionBack.getWidth());
            height = (int) typeBody.getRealHeight(positionBack.getHeight());
            trust = positionBack.getTrust();
        } else {
            centerX = i - yoloTypeBack.getDistX() * zhou;
            centerY = j - yoloTypeBack.getDistY() * zhou;
            width = (int) typeBody.getRealWidth(yoloTypeBack.getWidth());
            height = (int) typeBody.getRealHeight(yoloTypeBack.getHeight());
            trust = yoloTypeBack.getTrust();
        }
        int realX = (int) (centerX - height / 2f);
        int realY = (int) (centerY - width / 2f);
        if (realX < 0) {
            realX = 0;
        }
        if (realY < 0) {
            realY = 0;
        }
        if (realX + height > maxX) {
            realX = maxX - height;
        }
        if (realY + width > maxY) {
            realY = maxY - width;
        }
        if (powerTrust) {
            trust = myTrust;
        }
        if (trust > trustTh) {
            box = new Box();
            box.setX(realX);
            box.setY(realY);
            box.setxSize(height);
            box.setySize(width);
            box.setConfidence(trust);
            box.setTypeID(typeBody.getTypeID());
        }
        return box;
    }

    private List<OutBox> getOutBoxList(List<Box> boxes) {
        List<OutBox> outBoxes = new ArrayList<>();
        for (Box box : boxes) {
            OutBox outBox = new OutBox();
            outBox.setX(box.getY());
            outBox.setY(box.getX());
            outBox.setHeight(box.getxSize());
            outBox.setWidth(box.getySize());
            outBox.setTypeID(String.valueOf(box.getTypeID()));
            outBox.setTrust(box.getConfidence());
            outBox.setSoftmax(box.getSoftMax());
            outBoxes.add(outBox);
        }
        return outBoxes;
    }

    private Map<Integer, Float> toMappingID(Map<Integer, Float> typePd) {
        Map<Integer, Float> myTypePd = new HashMap<>();
        for (Map.Entry<Integer, Float> entry : typePd.entrySet()) {
            int mappingID = getMappingID(entry.getKey());
            float value = entry.getValue();
            myTypePd.put(mappingID, value);
        }
        return myTypePd;
    }

    private int getMappingID(int typeID) {
        int mapping = 0;
        for (TypeBody yb : typeBodies) {
            if (yb.getTypeID() == typeID) {
                mapping = yb.getMappingID();
                break;
            }
        }
        if (mapping == 0) {
            mapping = typeBodies.size() + 1;
        }
        return mapping;
    }

    public List<OutBox> look(ThreeChannelMatrix th, long eventID, Map<Integer, Float> typePd, Preprocess preprocess) throws Exception {
        if (ready == 0) {
            throw new Exception("该模型没经过训练");
        } else if (ready == 1) {
            throw new Exception("该模型没经过位置训练 请加载模型后，再通过toStudy方法将其中的布尔参数 改为false 进行再次训练");
        } else if (ready == 2) {
            throw new Exception("该模型没有经过类别训练 请加载模型后，再通过toStudy方法将其中的布尔参数 改为true 进行再次训练");
        }
        Map<Integer, Float> myPd = null;
        if (typePd != null && !typePd.isEmpty()) {
            myPd = toMappingID(typePd);
        }
        int x = th.getX();
        int y = th.getY();
        List<Box> boxes = new ArrayList<>();
        NMS nms = new NMS(iouTh);
        SoftNMS softNMS = SoftNMS.linear(iouTh, softNMSTh);
        YoloTypeBack yoloTypeBack = new YoloTypeBack();
        PositionBack positionBack = new PositionBack();
        for (int i = 0; i <= x - winHeight; i += heightStep) {
            for (int j = 0; j <= y - winWidth; j += widthStep) {
                yoloTypeBack.clear();
                if (preprocess == null || preprocess.pass(i, j, winHeight, winWidth)) {
                    ThreeChannelMatrix myTh = th.cutChannel(i, j, winHeight, winWidth);
                    if (resnet) {
                        resnetManager.getRestNetInput().postFeature(myTh, yoloTypeBack, eventID, false, myPd);
                        int mappingID = yoloTypeBack.getId();//映射id
                        float out = yoloTypeBack.getOut();
                        if (mappingID != typeBodies.size() + 1 && out > pth) {
                            TypeBody typeBody = getTypeBodyByMappingID(mappingID);
                            Box box = getBox(i, j, x, y, null, typeBody, yoloTypeBack, out);
                            if (box != null) {
                                box.setSoftMax(out);
                                boxes.add(box);
                            }
                        }
                    } else {
                        study(eventID, typeNerveManager.getConvInput(), myTh, false, null, yoloTypeBack, myPd);
                        int mappingID = yoloTypeBack.getId();//映射id
                        float out = yoloTypeBack.getOut();
                        if (mappingID != typeBodies.size() + 1 && out > pth) {
                            TypeBody typeBody = getTypeBodyByMappingID(mappingID);
                            SensoryNerve convInput = typeBody.getPositionNerveManager().getConvInput();
                            study(eventID, convInput, myTh, false, null, positionBack, null);
                            Box box = getBox(i, j, x, y, positionBack, typeBody, null, out);
                            if (box != null) {
                                box.setSoftMax(out);
                                boxes.add(box);
                            }
                        }
                    }
                }
            }
        }
        if (boxes.isEmpty()) {
            return null;
        }
        if (this.softNMS) {
            return getOutBoxList(softNMS.start(boxes));
        } else {
            return getOutBoxList(nms.start(boxes));
        }
    }

    public List<OutBox> testType(ThreeChannelMatrix th, long eventID, Map<Integer, Float> typePd) throws Exception {
        if (resnet) {
            throw new IllegalAccessException("大型网络不可以使用该测试方法");
        }
        int x = th.getX();
        int y = th.getY();
        Map<Integer, Float> myPd = null;
        if (typePd != null && !typePd.isEmpty()) {
            myPd = toMappingID(typePd);
        }
        List<Box> boxes = new ArrayList<>();
        for (int i = 0; i <= x - winHeight; i += heightStep) {
            for (int j = 0; j <= y - winWidth; j += widthStep) {
                YoloTypeBack yoloTypeBack = new YoloTypeBack();
                ThreeChannelMatrix myTh = th.cutChannel(i, j, winHeight, winWidth);
                study(eventID, typeNerveManager.getConvInput(), myTh, false, null, yoloTypeBack, myPd);
                int mappingID = yoloTypeBack.getId();//映射id
                float out = yoloTypeBack.getOut();
                if (mappingID != typeBodies.size() + 1 && out > pth) {
                    TypeBody typeBody = getTypeBodyByMappingID(mappingID);
                    Box box = new Box();
                    box.setX(i);
                    box.setY(j);
                    box.setxSize(winHeight);
                    box.setySize(winWidth);
                    box.setTypeID(typeBody.getTypeID());
                    boxes.add(box);
                }
            }
        }
        if (boxes.isEmpty()) {
            return null;
        }
        return getOutBoxList(boxes);
    }

    public void toStudy(List<YoloSample> yoloSamples, OutBack logOutBack, boolean studyType) throws Exception {
        if (resnet) {
            throw new IllegalAccessException("大型网络使用toStudyByResNet()方法调用训练");
        }
        for (YoloSample yoloSample : yoloSamples) {
            List<YoloBody> yoloBodies = yoloSample.getYoloBodies();
            for (YoloBody yoloBody : yoloBodies) {
                insertYoloBody(yoloBody);
            }
        }
        for (int i = 0; i < enh; i++) {
            System.out.println("第===========================" + i + "次" + "共" + enh + "次");
            int index = 0;
            for (YoloSample yoloSample : yoloSamples) {
                index++;
                System.out.println("index:" + index + ",size:" + yoloSamples.size());
                study(yoloSample, logOutBack, studyType);
            }
        }
        if (studyType) {
            ready = ready | 1;
        } else {
            ready = ready | 2;
        }
    }

    public void toStudyByResNet(List<YoloSample> yoloSamples, OutBack logOutBack) throws Exception {
        if (!resnet) {
            throw new IllegalAccessException("小型网络使用toStudy()方法进行训练");
        }
        for (YoloSample yoloSample : yoloSamples) {
            List<YoloBody> yoloBodies = yoloSample.getYoloBodies();
            for (YoloBody yoloBody : yoloBodies) {
                insertYoloBody(yoloBody);
            }
        }
        for (int i = 0; i < enh; i++) {
            System.out.println("第===========================" + i + "次" + "共" + enh + "次");
            int index = 0;
            for (YoloSample yoloSample : yoloSamples) {
                index++;
                System.out.println("index:" + index + ",size:" + yoloSamples.size());
                studyResNet(yoloSample, logOutBack);
            }
        }
        ready = 3;
    }

    private Box changeBox(YoloBody yoloBody) {
        Box box = new Box();
        box.setX(yoloBody.getY());
        box.setY(yoloBody.getX());
        box.setTypeID(yoloBody.getTypeID());
        box.setxSize(yoloBody.getHeight());
        box.setySize(yoloBody.getWidth());
        return box;
    }

    private YoloMessage containSample(List<Box> boxes, Box testBox, NMS nms, int i, int j) {
        float maxIou = 0;
        boolean isBackGround = true;
        Box myBox = null;
        YoloMessage yoloMessage = null;
        for (Box box : boxes) {
            float iou = nms.getSRatio(testBox, box, false);
            if (iou > otherPTh) {
                isBackGround = false;
            }
            if (iou > containIouTh && iou > maxIou) {//有相交
                maxIou = iou;
                myBox = box;
            }
        }
        if (myBox != null) {
            yoloMessage = new YoloMessage();
            int centerX = myBox.getX() + myBox.getxSize() / 2;
            int centerY = myBox.getY() + myBox.getySize() / 2;
            float zhou = winHeight + winWidth;
            float distX = (float) (i - centerX) / zhou;
            float distY = (float) (j - centerY) / zhou;
            TypeBody typeBody = getTypeBodyByTypeID(myBox.getTypeID());
            float height = typeBody.getOneHeight(myBox.getxSize());
            float width = typeBody.getOneWidth(myBox.getySize());
            float trust = 0;
            if (centerX >= i && centerX <= (i + winHeight) && centerY >= j && centerY <= (j + winWidth)) {
                trust = 1;
            }
            yoloMessage.setWidth(width);
            yoloMessage.setHeight(height);
            yoloMessage.setDistX(distX);
            yoloMessage.setDistY(distY);
            yoloMessage.setTrust(trust);
            yoloMessage.setMappingID(typeBody.getMappingID());
            yoloMessage.setTypeBody(typeBody);
        } else if (isBackGround) {
            yoloMessage = new YoloMessage();
            yoloMessage.setBackGround(true);
            yoloMessage.setMappingID(typeBodies.size() + 1);
        }
        return yoloMessage;
    }

    private List<Box> getBoxes(List<YoloBody> yoloBodies) {
        List<Box> boxes = new ArrayList<>();
        for (YoloBody yoloBody : yoloBodies) {
            boxes.add(changeBox(yoloBody));
        }
        return boxes;
    }

    private List<YoloMessage> anySort(List<YoloMessage> sentences) {//做乱序
        Random random = new Random();
        List<YoloMessage> sent = new ArrayList<>();
        int time = sentences.size();
        for (int i = 0; i < time; i++) {
            int size = sentences.size();
            int index = random.nextInt(size);
            sent.add(sentences.get(index));
            sentences.remove(index);
        }
        return sent;
    }

    private List<BatchBody> balance(List<YoloMessage> yoloMessageList) throws Exception {//样本强制均衡
        Map<Integer, List<YoloMessage>> yoloMessageMapping = new HashMap<>();
        for (YoloMessage yoloMessage : yoloMessageList) {
            int mappingID = yoloMessage.getMappingID();
            if (yoloMessageMapping.containsKey(mappingID)) {
                yoloMessageMapping.get(mappingID).add(yoloMessage);
            } else {
                List<YoloMessage> yoloMessages = new ArrayList<>();
                yoloMessages.add(yoloMessage);
                yoloMessageMapping.put(mappingID, yoloMessages);
            }
        }
        int index = 0;
        int batchSize = resYoloConfig.getBatchSize();
        List<BatchBody> batchBodies = new ArrayList<>();
        do {
            for (Map.Entry<Integer, List<YoloMessage>> entry : yoloMessageMapping.entrySet()) {
                List<YoloMessage> yoloMessages = entry.getValue();
                int size = yoloMessages.size();
                BatchBody batchBody = new BatchBody();
                Map<Integer, Float> EMap = new HashMap<>();
                if (size > index) {
                    YoloMessage yoloMessage = yoloMessages.get(index);
                    if (!yoloMessage.isBackGround()) {
                        Map<Integer, Float> E2 = getPositonE(yoloMessage);
                        batchBody.setE2(E2);
                    }
                    EMap.put(yoloMessage.getMappingID(), 1f);
                    batchBody.insertPicture(yoloMessage.getPic());
                } else {
                    int myIndex = index % size;
                    YoloMessage yoloMessage = yoloMessages.get(myIndex);
                    if (!yoloMessage.isBackGround()) {
                        Map<Integer, Float> E2 = getPositonE(yoloMessage);
                        batchBody.setE2(E2);
                    }
                    EMap.put(yoloMessage.getMappingID(), 1f);
                    batchBody.insertPicture(yoloMessage.getPic().copy());
                }
                batchBody.setE(EMap);
                batchBodies.add(batchBody);
                index++;
                if (index == batchSize) {
                    break;
                }
            }
        } while (index < batchSize);
        return batchBodies;
    }

    private List<YoloMessage> getMessage(YoloSample yoloSample) throws IllegalAccessException {
        List<YoloBody> yoloBodies = yoloSample.getYoloBodies();//集合
        List<YoloMessage> yoloMessageList = new ArrayList<>();
        List<Box> boxes = getBoxes(yoloBodies);
        String url = yoloSample.getLocationURL();//地址
        NMS nms = new NMS(iouTh);
        ThreeChannelMatrix pic = Picture.getThreeMatrix(url, false);
        int stepX = (int) (winHeight * stepReduce);
        int stepY = (int) (winWidth * stepReduce);
        if (stepX < 1 || stepY < 1) {
            throw new IllegalAccessException("训练步长收缩后步长必须大于0");
        }
        for (int i = 0; i <= pic.getX() - winHeight; i += stepX) {
            for (int j = 0; j <= pic.getY() - winWidth; j += stepY) {
                Box testBox = new Box();
                testBox.setX(i);
                testBox.setY(j);
                testBox.setxSize(winHeight);
                testBox.setySize(winWidth);
                YoloMessage yoloMessage = containSample(boxes, testBox, nms, i, j);
                if (yoloMessage != null) {
                    yoloMessage.setPic(pic.cutChannel(i, j, winHeight, winWidth));
                    yoloMessageList.add(yoloMessage);
                }
            }
        }
        return yoloMessageList;
    }

    private void studyResNet(YoloSample yoloSample, OutBack logOutBack) throws Exception {
        List<YoloMessage> yoloMessageList = getMessage(yoloSample);
        if (!yoloMessageList.isEmpty()) {
            List<YoloMessage> myYoloMessageList = anySort(yoloMessageList);
            List<BatchBody> batchBodies = balance(myYoloMessageList);
            studyImageByResnet(logOutBack, batchBodies);
        }
    }

    private void study(YoloSample yoloSample, OutBack logOutBack, boolean studyType) throws Exception {//
        List<YoloMessage> yoloMessageList = getMessage(yoloSample);
        if (!yoloMessageList.isEmpty()) {
            studyImage(anySort(yoloMessageList), logOutBack, studyType);
        }
    }

    public TypeBody getTypeBodyByMappingID(int mappingID) {
        TypeBody ty = null;
        for (TypeBody yb : typeBodies) {
            if (yb.getMappingID() == mappingID) {
                ty = yb;
                break;
            }
        }
        return ty;
    }

    public TypeBody getTypeBodyByTypeID(int typeID) {
        TypeBody ty = null;
        for (TypeBody yb : typeBodies) {
            if (yb.getTypeID() == typeID) {
                ty = yb;
                break;
            }
        }
        return ty;
    }

    private void studyImageByResnet(OutBack logOutBack, List<BatchBody> batchBodies) throws Exception {
        ResnetInput resnetInput = resnetManager.getRestNetInput();
        resnetInput.studyFeature(batchBodies, logOutBack, 1, pd);
    }

    private void studyImage(List<YoloMessage> yoloMessageList, OutBack logOutBack, boolean studyType) throws Exception {
        for (YoloMessage yoloMessage : yoloMessageList) {
            ThreeChannelMatrix small = yoloMessage.getPic();
            if (studyType) {
                Map<Integer, Float> typeE = new HashMap<>();
                int mappingID = yoloMessage.getMappingID();
                typeE.put(mappingID, 1f);
                study(1, typeNerveManager.getConvInput(), small, true, typeE, logOutBack, pd);
            } else {
                if (!yoloMessage.isBackGround()) {
                    studyPosition(yoloMessage, small, logOutBack);
                }
            }
        }

    }

    private Map<Integer, Float> getPositonE(YoloMessage yoloMessage) {
        Map<Integer, Float> positionE = new HashMap<>();
        positionE.put(1, yoloMessage.getDistX());
        positionE.put(2, yoloMessage.getDistY());
        positionE.put(3, yoloMessage.getWidth());
        positionE.put(4, yoloMessage.getHeight());
        positionE.put(5, yoloMessage.getTrust());
        return positionE;
    }

    private void studyPosition(YoloMessage yoloMessage, ThreeChannelMatrix small, OutBack logOutBack) throws Exception {
        Map<Integer, Float> positionE = getPositonE(yoloMessage);
        NerveManager position = yoloMessage.getTypeBody().getPositionNerveManager();
        study(2, position.getConvInput(), small, true, positionE, logOutBack, null);
    }

    private void study(long eventID, SensoryNerve convInput, ThreeChannelMatrix feature, boolean isStudy,
                       Map<Integer, Float> E, OutBack back, Map<Integer, Float> pd) throws Exception {
        convInput.postThreeChannelMatrix(eventID, feature, isStudy, E, back, false, pd);
    }
}
